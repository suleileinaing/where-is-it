"""Replay one personal video with the ch08 appearance rule or current history rule.

The baseline reproduces ch08 pp. 8–11's per-class 0 -> 1 posting trigger.
Both modes reuse current inference, authentication and REST storage so only the
trigger changes. This is a rule reproduction, not an unmodified lecture system.
Uploads are real and subject to the server's retention policy. Use a dedicated
measurement owner, not a read-only viewer or the account holding demo evidence.
"""
import argparse
import os
from collections import Counter
from pathlib import Path
import sys

YOLO_ROOT = Path(__file__).resolve().parents[1] / 'Edge_System' / 'yolov5'
sys.path.insert(0, str(YOLO_ROOT))

from changedetection import ChangeDetection


class Ch08AppearanceRule(ChangeDetection):
    def __init__(self, *args, **kwargs):
        super().__init__(*args, **kwargs)
        self.previous_classes = set()

    def add(self, detections, image):
        boxes = {}
        for x1, y1, x2, y2, confidence, class_id in detections:
            name = self.names[int(class_id)]
            boxes.setdefault(name, []).append((x1, y1, x2, y2))
        appeared = set(boxes) - self.previous_classes
        self.previous_classes = set(boxes)
        if appeared:
            self.send(image, {name: boxes[name] for name in sorted(appeared)})


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--mode', choices=('baseline', 'current'), required=True)
    parser.add_argument('--source', type=Path, required=True, help='The same personal video file for both runs')
    parser.add_argument('--view-img', action='store_true')
    options = parser.parse_args()
    if not options.source.is_file():
        parser.error('--source must be an existing personal video file, not a webcam number')

    import cv2
    import detect

    capture = cv2.VideoCapture(str(options.source.resolve()))
    if not capture.isOpened():
        parser.error('Cannot open the input video')
    fps = capture.get(cv2.CAP_PROP_FPS)
    frames = capture.get(cv2.CAP_PROP_FRAME_COUNT)
    capture.release()
    print(f'5959 comparison: mode={options.mode}, source={options.source.resolve()}', flush=True)
    print(f'Input: frames={frames:.0f}, fps={fps:.2f}, duration={frames / fps if fps else 0:.2f}s', flush=True)
    print('Both modes: YOLOv5s, bottle only (COCO class 39), confidence 0.25.', flush=True)
    print('Baseline reproduces only the ch08 appearance trigger; current auth/API are shared.', flush=True)
    print('REAL CLOUD UPLOADS: sign in with a dedicated measurement owner. Do not use prof5959.', flush=True)
    counts = Counter()
    rule = Ch08AppearanceRule if options.mode == 'baseline' else ChangeDetection

    class MeasuredRule(rule):
        def send(self, image, boxes):
            result = super().send(image, boxes)
            if result is not None:
                counts['successful_posts'] += 1
                counts['bottle_sightings'] += int('bottle' in boxes)
            return result

    detect.ChangeDetection = MeasuredRule
    os.environ['EODITJI_CAMERA_NAME'] = f'5959 comparison {options.mode}'
    detect.run(
        weights=YOLO_ROOT / 'yolov5s.pt', source=str(options.source.resolve()),
        data=YOLO_ROOT / 'data/coco128.yaml', classes=[39], conf_thres=0.25,
        source_type='cctv', view_img=options.view_img, nosave=True,
        project=YOLO_ROOT / 'runs' / 'comparison', name=options.mode, exist_ok=True,
    )
    print(f'5959 MEASURED RESULT: mode={options.mode}, successful_posts={counts["successful_posts"]}, '
          f'bottle_sightings={counts["bottle_sightings"]}', flush=True)
    print('Count distinct photographed positions separately; more posts alone is not proof of improvement.')


if __name__ == '__main__':
    main()
