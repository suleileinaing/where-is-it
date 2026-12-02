import getpass
import json
import os
from datetime import datetime, timezone
from math import hypot
from time import monotonic

import cv2
import requests


class ChangeDetection:
    def __init__(self, names, source_type='cctv', target_class=None, token=None):
        if source_type not in ('cctv', 'phone'):
            raise ValueError('source_type must be cctv or phone')
        target_class = target_class.strip().lower() if target_class else None
        supported = names.values() if isinstance(names, dict) else names
        if source_type == 'phone' and target_class not in supported:
            raise ValueError('Phone search requires a supported YOLO target_class')
        self.names = names
        self.source_type = source_type
        self.target_class = target_class
        self.camera_name = os.environ.get(
            'EODITJI_CAMERA_NAME', 'Phone Camera' if source_type == 'phone' else 'CCTV',
        )
        self.host = os.environ.get('PHOTO_BLOG_HOST', 'http://127.0.0.1:8000').rstrip('/')
        self.movement_threshold = 0.10
        self.records = {}
        self.pending = {}
        self.last_request_at = {}

        if token is None:
            username = input('Django username: ')
            password = getpass.getpass('Django password: ')
            response = requests.post(
                self.host + '/api-token-auth/',
                data={'username': username, 'password': password}, timeout=10,
            )
            response.raise_for_status()
            token = response.json()['token']
            print('Django login successful.')
        self.token = token

    def moved(self, previous, current):
        # Match nearby centers within a class; this does not identify individual objects.
        if len(previous) != len(current):
            return True
        distance = max(
            max(min(hypot(x - a, y - b) for a, b in current) for x, y in previous),
            max(min(hypot(x - a, y - b) for a, b in previous) for x, y in current),
        )
        return distance >= self.movement_threshold

    def add(self, detections, image):
        height, width = image.shape[:2]
        centers = {}
        boxes = {}
        for x1, y1, x2, y2, confidence, class_id in detections:
            name = self.names[int(class_id)]
            if self.source_type == 'phone' and name != self.target_class:
                continue
            centers.setdefault(name, []).append(((x1 + x2) / (2 * width), (y1 + y2) / (2 * height)))
            boxes.setdefault(name, []).append((x1, y1, x2, y2))

        now = monotonic()
        for name in list(self.pending):
            if name not in centers:
                del self.pending[name]
        ready = []
        heartbeats = {}
        for name, positions in centers.items():
            record = self.records.get(name)
            if self.source_type == 'phone' and record is not None:
                continue
            changed = record is None or self.moved(record['positions'], positions)
            if changed:
                candidate = self.pending.get(name)
                if candidate is None or (
                    self.source_type == 'cctv' and self.moved(candidate['positions'], positions)
                ):
                    candidate = {'positions': positions, 'since': now, 'frames': 0}
                    self.pending[name] = candidate
                candidate['frames'] += 1
                confirmation_seconds = 0.15 if self.source_type == 'phone' else 0.5
                confirmed = candidate['frames'] >= 3 and now - candidate['since'] >= confirmation_seconds
                if confirmed and now - self.last_request_at.get(name, float('-inf')) >= 2:
                    ready.append(name)
            else:
                self.pending.pop(name, None)
                if now - self.last_request_at.get(name, record['seen_at']) >= 2:
                    heartbeats.setdefault(record['id'], []).append(name)

        if ready:
            # One JPEG for this frame, with all detected classes and their boxes.
            for name in centers:
                self.last_request_at[name] = now
            saved = self.send(image, boxes)
            if saved is not None:
                for name, positions in centers.items():
                    self.records[name] = {'id': saved['id'], 'positions': positions, 'seen_at': now}
                    self.pending.pop(name, None)
                return
        for post_id, names in heartbeats.items():
            for name in names:
                self.last_request_at[name] = now
            if self.update_seen(post_id, names):
                for name in names:
                    self.records[name]['seen_at'] = now

    def send(self, image, boxes):
        # Save a clean whole frame once; coordinates are drawn by the viewer later.
        height, width = image.shape[:2]
        scale = min(1, 960 / max(height, width))
        snapshot = cv2.resize(image, (max(1, round(width * scale)), max(1, round(height * scale))))
        encoded, jpeg = cv2.imencode('.jpg', snapshot, [cv2.IMWRITE_JPEG_QUALITY, 85])
        if not encoded:
            return None
        seen_at = datetime.now(timezone.utc).isoformat()
        objects = []
        for name, coordinates in boxes.items():
            normalized = [[
                max(0, min(1, x1 / width)), max(0, min(1, y1 / height)),
                max(0, min(1, x2 / width)), max(0, min(1, y2 / height)),
            ] for x1, y1, x2, y2 in coordinates if x2 > x1 and y2 > y1]
            if normalized:
                objects.append({'object_class': name, 'last_seen_at': seen_at, 'boxes': normalized})
        if not objects:
            return None
        names = ', '.join(row['object_class'] for row in objects)
        try:
            response = requests.post(
                self.host + '/api_root/Post/',
                headers={'Authorization': 'Token ' + self.token},
                data={
                    'title': f'5959 · {self.source_type.upper()} · {names}'[:200],
                    'text': f'{self.camera_name} · {names}',
                    'source_type': self.source_type,
                    'camera_name': self.camera_name,
                    'objects_json': json.dumps(objects),
                },
                files={'image': ('frame.jpg', jpeg.tobytes(), 'image/jpeg')},
                timeout=(3, 10),
            )
            response.raise_for_status()
            result = response.json()
            print(f"Saved frame: post={result['id']} classes={names} source={self.source_type}")
            return result
        except requests.RequestException as error:
            print(f'Frame upload failed: {error}')
            return None

    def update_seen(self, post_id, names):
        try:
            response = requests.patch(
                self.host + f'/api_root/Post/{post_id}/seen/',
                headers={'Authorization': 'Token ' + self.token},
                json={'last_seen_at': datetime.now(timezone.utc).isoformat(), 'object_classes': names},
                timeout=(3, 10),
            )
            if response.status_code == 404:
                # A deleted post cannot receive heartbeats; the next sighting must be saved again.
                for name in names:
                    self.records.pop(name, None)
                print(f'Post {post_id} was deleted; its visible objects will be saved again.')
                return False
            response.raise_for_status()
            return True
        except requests.RequestException as error:
            print(f'Last-seen update failed: {error}')
            return False
