"""Focused checks for the phone WebSocket protocol; no camera or Django writes."""
import json
import struct
import unittest
from unittest.mock import Mock, patch

import cv2
import numpy as np

from phone_server import PhoneServer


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


if __name__ == '__main__':
    unittest.main()
