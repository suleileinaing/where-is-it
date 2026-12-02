"""Phone camera frames over the ch09 WebSocket pattern, using the existing YOLOv5 model."""
import argparse
import asyncio
import hmac
import json
import struct
from datetime import datetime, timezone
from pathlib import Path
from time import perf_counter

import cv2
import numpy as np
from websockets.asyncio.server import serve
from websockets.exceptions import ConnectionClosed

from changedetection import ChangeDetection

ROOT = Path(__file__).resolve().parent


class YoloDetector:
    def __init__(self, weights, confidence):
        import torch
        from models.common import DetectMultiBackend
        from utils.torch_utils import select_device

        self.torch = torch
        self.device = select_device('cpu')
        self.model = DetectMultiBackend(weights, device=self.device, data=ROOT / 'data/coco128.yaml')
        self.names = self.model.names
        self.confidence = confidence
        self.model.warmup(imgsz=(1, 3, 640, 640))

    def detect(self, frame, target_id):
        from utils.augmentations import letterbox
        from utils.general import non_max_suppression, scale_boxes

        start = perf_counter()
        image = letterbox(frame, new_shape=(640, 640), stride=self.model.stride, auto=True)[0]
        image = np.ascontiguousarray(image.transpose((2, 0, 1))[::-1])
        tensor = self.torch.from_numpy(image).to(self.device).float() / 255.0
        tensor = tensor.unsqueeze(0)
        with self.torch.inference_mode():
            prediction = self.model(tensor)
            detections = non_max_suppression(
                prediction, self.confidence, 0.45, classes=[target_id], max_det=30,
            )[0]
            if len(detections):
                detections[:, :4] = scale_boxes(tensor.shape[2:], detections[:, :4], frame.shape).round()
        boxes = [row[:4].tolist() for row in detections]
        return boxes, round((perf_counter() - start) * 1000, 1)


class PhoneServer:
    def __init__(self, detector, recorder):
        self.detector = detector
        self.recorder = recorder
        self.inference_lock = asyncio.Lock()

    async def handle(self, websocket):
        try:
            hello = json.loads(await asyncio.wait_for(websocket.recv(), timeout=10))
            if not isinstance(hello, dict):
                raise ValueError('Expected a search request.')
            token = hello.get('token', '')
            if not isinstance(token, str) or not hmac.compare_digest(token, self.recorder.token):
                await websocket.close(code=1008, reason='Invalid account token')
                return
            target = str(hello.get('target_class', '')).strip().lower()
            names = self.detector.names
            items = names.items() if isinstance(names, dict) else enumerate(names)
            target_id = next((key for key, name in items if name == target), None)
            if target_id is None:
                raise ValueError('Choose a supported YOLO class.')
            recorder = ChangeDetection(names, 'phone', target, token=self.recorder.token)
            consecutive = 0
            last_frame_id = -1
            await websocket.send(json.dumps({'type': 'ready', 'target_class': target}))
            async for message in websocket:
                if not isinstance(message, bytes) or len(message) <= 8:
                    raise ValueError('Expected an 8-byte frame ID followed by a JPEG.')
                frame_id = struct.unpack('>Q', message[:8])[0]
                if frame_id <= last_frame_id:
                    raise ValueError('Frame IDs must increase.')
                last_frame_id = frame_id
                frame = cv2.imdecode(np.frombuffer(message[8:], np.uint8), cv2.IMREAD_COLOR)
                if frame is None:
                    raise ValueError('Cannot decode camera frame.')
                async with self.inference_lock:
                    boxes, inference_ms = await asyncio.to_thread(self.detector.detect, frame, target_id)
                height, width = frame.shape[:2]
                normalized = [[x1 / width, y1 / height, x2 / width, y2 / height]
                              for x1, y1, x2, y2 in boxes]
                consecutive = consecutive + 1 if boxes else 0
                found = consecutive >= 3
                objects = [] if not boxes else [{
                    'object_class': target,
                    'last_seen_at': datetime.now(timezone.utc).isoformat(),
                    'boxes': normalized,
                }]
                await websocket.send(json.dumps({
                    'type': 'result', 'frame_id': frame_id, 'found': found,
                    'inference_ms': inference_ms, 'objects': objects,
                }))
                print(f'frame={frame_id} target={target} found={found} inference_ms={inference_ms}', flush=True)
                if found:
                    # Respond first; saving to Django must not delay the found-frame display.
                    saved = await asyncio.to_thread(recorder.send, frame, {target: boxes})
                    await websocket.send(json.dumps({
                        'type': 'history_saved', 'saved': saved is not None,
                        'post_id': saved['id'] if saved else None,
                        'post_title': saved.get('title', '') if saved else '',
                    }))
                    await websocket.close(code=1000, reason='Search finished')
                    return
        except ConnectionClosed:
            return
        except (ValueError, TypeError, asyncio.TimeoutError) as error:
            await websocket.send(json.dumps({'type': 'error', 'message': str(error)}))
            await websocket.close(code=1008, reason='Invalid search data')


async def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('--weights', type=Path, default=ROOT / 'yolov5s.pt')
    parser.add_argument('--host', default='127.0.0.1')
    parser.add_argument('--port', type=int, default=8765)
    parser.add_argument('--conf-thres', type=float, default=0.4)
    options = parser.parse_args()
    detector = YoloDetector(options.weights, options.conf_thres)
    recorder = ChangeDetection(detector.names)
    server = PhoneServer(detector, recorder)
    async with serve(server.handle, options.host, options.port, max_size=2 * 1024 * 1024,
                     max_queue=1, compression=None):
        print(f'Phone Edge ready at ws://{options.host}:{options.port}', flush=True)
        await asyncio.get_running_loop().create_future()


if __name__ == '__main__':
    try:
        asyncio.run(main())
    except KeyboardInterrupt:
        print('Phone Edge stopped.')
