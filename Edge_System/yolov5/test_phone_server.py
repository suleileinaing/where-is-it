"""Focused checks for the phone WebSocket protocol; no camera or Django writes."""
import json
import struct
import unittest
from unittest.mock import Mock, patch

import cv2
import numpy as np

from phone_server import PhoneServer
from changedetection import ChangeDetection


class FakeSocket:
    def __init__(self, token='test-token', target='bottle', frames=()):
        self.hello = json.dumps({'token': token, 'target_class': target})
        self.frames = iter(frames)
        self.sent = []
        self.closed = None

    async def recv(self):
        return self.hello

    def __aiter__(self):
        return self

    async def __anext__(self):
        try:
            return next(self.frames)
        except StopIteration:
            raise StopAsyncIteration

    async def send(self, message):
        self.sent.append(json.loads(message))

    async def close(self, code, reason):
        self.closed = code


def frame_packet(frame_id):
    _, jpeg = cv2.imencode('.jpg', np.zeros((100, 200, 3), np.uint8))
    return struct.pack('>Q', frame_id) + jpeg.tobytes()


class PhoneProtocolTests(unittest.IsolatedAsyncioTestCase):
    def setUp(self):
        self.detector = Mock()
        self.detector.names = {0: 'bottle'}
        self.detector.detect.return_value = ([[20, 10, 80, 90]], 2.0)
        self.server = PhoneServer(self.detector, Mock(token='test-token'))

    async def test_three_frames_then_one_shared_history_upload(self):
        socket = FakeSocket(frames=[frame_packet(i) for i in range(1, 5)])
        recorder = Mock()
        def save_after_result(*args):
            self.assertEqual(socket.sent[-1]['type'], 'result')
            self.assertTrue(socket.sent[-1]['found'])
            return {'id': 99}
        recorder.send.side_effect = save_after_result
        with patch('phone_server.ChangeDetection', return_value=recorder):
            await self.server.handle(socket)
        results = [row for row in socket.sent if row['type'] == 'result']
        self.assertEqual([row['frame_id'] for row in results], [1, 2, 3])
        self.assertEqual([row['found'] for row in results], [False, False, True])
        self.assertEqual(results[-1]['objects'][0]['boxes'], [[.1, .1, .4, .9]])
        recorder.send.assert_called_once()
        self.assertEqual(socket.sent[-1]['post_id'], 99)
        self.assertEqual(socket.closed, 1000)

    async def test_invalid_token_and_class_are_rejected(self):
        socket = FakeSocket(token='wrong')
        await self.server.handle(socket)
        self.assertEqual(socket.closed, 1008)
        self.detector.detect.assert_not_called()
        socket = FakeSocket(target='keys')
        await self.server.handle(socket)
        self.assertEqual(socket.sent[-1]['type'], 'error')

    async def test_malformed_and_nonincreasing_frame_ids_are_rejected(self):
        for frames in [[b'bad'], [frame_packet(1), frame_packet(1)]]:
            socket = FakeSocket(frames=frames)
            with patch('phone_server.ChangeDetection'):
                await self.server.handle(socket)
            self.assertEqual(socket.sent[-1]['type'], 'error')
            self.assertEqual(socket.closed, 1008)

    async def test_detection_gap_resets_confirmation(self):
        self.detector.detect.side_effect = [([[20, 10, 80, 90]], 1), ([], 1), ([[20, 10, 80, 90]], 1)]
        socket = FakeSocket(frames=[frame_packet(i) for i in range(1, 4)])
        with patch('phone_server.ChangeDetection') as recorder:
            await self.server.handle(socket)
        self.assertFalse(any(row.get('found') for row in socket.sent))
        recorder.return_value.send.assert_not_called()



class ObjectHistoryTests(unittest.TestCase):
    def test_moving_person_does_not_add_stationary_bottle_history(self):
        recorder = ChangeDetection({0: 'bottle', 1: 'person'}, token='test-token')
        recorder.send = Mock(side_effect=[{'id': 10}, {'id': 11}, {'id': 12}])
        recorder.update_seen = Mock(return_value=True)
        image = np.zeros((100, 100, 3), np.uint8)
        bottle = [10, 10, 20, 30, .9, 0]
        person = [40, 10, 50, 50, .9, 1]
        moved_person = [70, 10, 80, 50, .9, 1]
        moved_bottle = [30, 10, 40, 30, .9, 0]
        with patch('changedetection.monotonic') as clock:
            for now, detections in [
                (0, [bottle, person]), (.3, [bottle, person]), (.6, [bottle, person]),
                (3, [bottle, moved_person]), (3.3, [bottle, moved_person]),
                (3.6, [bottle, moved_person]),
            ]:
                clock.return_value = now
                recorder.add(detections, image)
            self.assertEqual(set(recorder.send.call_args.args[1]), {'person'})
            self.assertEqual(recorder.records['bottle']['id'], 10)
            self.assertEqual(recorder.records['person']['id'], 11)
            recorder.update_seen.assert_any_call(10, ['bottle'])
            # A real bottle move must still produce a new bottle sighting.
            for now in (6, 6.3, 6.6):
                clock.return_value = now
                recorder.add([moved_bottle, moved_person], image)
            self.assertEqual(set(recorder.send.call_args.args[1]), {'bottle'})
            self.assertEqual(recorder.records['bottle']['id'], 12)
            self.assertEqual(recorder.records['person']['id'], 11)

    def test_unconfirmed_class_is_not_prematurely_saved_with_ready_class(self):
        recorder = ChangeDetection({0: 'bottle', 1: 'person'}, token='test-token')
        recorder.send = Mock(return_value={'id': 10})
        image = np.zeros((100, 100, 3), np.uint8)
        bottle = [10, 10, 20, 30, .9, 0]
        person = [40, 10, 50, 50, .9, 1]
        with patch('changedetection.monotonic') as clock:
            for now, detections in [(0, [bottle]), (.3, [bottle]), (.6, [bottle, person])]:
                clock.return_value = now
                recorder.add(detections, image)
        self.assertEqual(set(recorder.send.call_args.args[1]), {'bottle'})
        self.assertNotIn('person', recorder.records)
        self.assertIn('person', recorder.pending)

if __name__ == '__main__':
    unittest.main()
