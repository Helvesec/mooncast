#!/usr/bin/env python3
"""Tests of the media server of the bench (bench/emulator/media_server.py):
python3 -m unittest bench/matrix/test_media_server.py

The stream without an end it gives out, the type it gives a playlist and the link that
leads elsewhere, asked of a server started on the loopback address for the test.
"""
import http.client
import os
import sys
import tempfile
import threading
import unittest

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, os.path.join(HERE, "..", "emulator"))
import media_server  # noqa: E402


class LiveStreamTest(unittest.TestCase):
    VOD = ("#EXTM3U\n#EXT-X-VERSION:3\n#EXT-X-TARGETDURATION:2\n#EXT-X-MEDIA-SEQUENCE:0\n"
           "#EXT-X-PLAYLIST-TYPE:VOD\n" + "".join(
               "#EXTINF:2.000000,\nseg-%03d.ts\n" % number for number in range(6))
           + "#EXT-X-ENDLIST\n")

    def test_the_window_slides_by_one_segment_each_time_one_has_passed(self):
        segments = [2.0] * 6
        self.assertEqual((0, 3, False), media_server.live_window(segments, 0))
        self.assertEqual((0, 3, False), media_server.live_window(segments, 1.9))
        self.assertEqual((1, 3, False), media_server.live_window(segments, 2.0))
        self.assertEqual((2, 3, False), media_server.live_window(segments, 5.9))
        self.assertEqual((3, 3, True), media_server.live_window(segments, 6.0))
        self.assertEqual((3, 3, True), media_server.live_window(segments, 600))
        self.assertEqual((0, 2, True), media_server.live_window([2.0, 2.0], 0))

    def test_a_stream_that_goes_on_names_its_window_and_no_end(self):
        self.assertEqual("#EXTM3U\n#EXT-X-VERSION:3\n#EXT-X-TARGETDURATION:2\n"
                         "#EXT-X-MEDIA-SEQUENCE:1\n#EXTINF:2.000000,\nseg-001.ts\n"
                         "#EXTINF:2.000000,\nseg-002.ts\n#EXTINF:2.000000,\nseg-003.ts\n",
                         media_server.live_playlist(self.VOD, 3))
        self.assertTrue(media_server.live_playlist(self.VOD, 60).endswith(
            "seg-005.ts\n#EXT-X-ENDLIST\n"))


class ServedTest(unittest.TestCase):
    def setUp(self):
        self.root = tempfile.TemporaryDirectory()
        self.addCleanup(self.root.cleanup)
        os.makedirs(os.path.join(self.root.name, "live"))
        os.makedirs(os.path.join(self.root.name, "go"))
        for name, text in (("live/vod.m3u8", LiveStreamTest.VOD),
                           ("go/play.redirect", "../stream\n"),
                           ("stream", "#EXTM3U\n#EXTINF:2.0,\nseg-000.ts\n"),
                           ("clip.bin", "no playlist")):
            with open(os.path.join(self.root.name, name), "w", encoding="utf-8") as out:
                out.write(text)
        directory = self.root.name

        class Handler(media_server.Handler):
            def __init__(self, *arguments, **named):
                super().__init__(*arguments, directory=directory, **named)

            def log_message(self, format, *args):
                pass

            def log_request(self, code="-", size="-"):
                pass

        self.server = media_server.http.server.ThreadingHTTPServer(("127.0.0.1", 0), Handler)
        threading.Thread(target=self.server.serve_forever, daemon=True).start()
        self.addCleanup(self.server.server_close)
        self.addCleanup(self.server.shutdown)
        media_server.live_streams.clear()

    def get(self, path):
        connection = http.client.HTTPConnection("127.0.0.1", self.server.server_address[1])
        self.addCleanup(connection.close)
        connection.request("GET", path)
        answer = connection.getresponse()
        self.location = answer.getheader("Location")
        return answer.status, answer.getheader("Content-Type"), answer.read().decode("utf-8")

    def test_live_m3u8_beside_a_vod_playlist_is_its_window_from_the_first_request(self):
        status, kind, text = self.get("/live/live.m3u8")
        self.assertEqual((200, media_server.PLAYLIST_TYPE), (status, kind))
        self.assertIn("#EXT-X-MEDIA-SEQUENCE:0\n", text)
        self.assertTrue(text.endswith("seg-002.ts\n"), text)
        self.assertNotIn("#EXT-X-ENDLIST", text)
        # Where there is no playlist to make a stream of, there is no stream.
        self.assertEqual(404, self.get("/live.m3u8")[0])

    def test_a_file_that_starts_as_a_playlist_is_typed_as_one_whatever_its_name(self):
        self.assertEqual((200, media_server.PLAYLIST_TYPE), self.get("/stream")[:2])
        self.assertNotEqual(media_server.PLAYLIST_TYPE, self.get("/clip.bin")[1])

    def test_a_name_with_a_note_that_says_where_it_leads_sends_whoever_asks_there(self):
        self.assertEqual((302, ""), self.get("/go/play?id=7")[::2])
        self.assertEqual("../stream", self.location)
        # A name without a note is still not there.
        self.assertEqual(404, self.get("/go/other")[0])


if __name__ == "__main__":
    unittest.main()
