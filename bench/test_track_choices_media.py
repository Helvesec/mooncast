"""The combined HLS bench cannot mix the 90-second ladder with 60-second sound."""
import importlib.util
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch


SCRIPT = Path(__file__).parent / "emulator/track_choices_media.py"
SPEC = importlib.util.spec_from_file_location("track_choices_media", SCRIPT)
MEDIA = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(MEDIA)


class TrackChoicesMediaTest(unittest.TestCase):
    def setUp(self):
        temporary = tempfile.TemporaryDirectory()
        self.addCleanup(temporary.cleanup)
        self.root = Path(temporary.name)
        for directory in ("ladder", "sound", "captions", "choices"):
            (self.root / directory).mkdir()
        for name in ("high", "mid", "low"):
            self.playlist("ladder/" + name + ".m3u8", 2, 90)
        for language in ("en", "fr"):
            self.playlist("sound/" + language + ".m3u8", 4, 60)
            self.playlist("captions/" + language + ".m3u8", 60, 60)
        self.master = self.root / "sound/choices-ladder.m3u8"

    def playlist(self, name, target, duration):
        content = f"#EXTM3U\n#EXT-X-TARGETDURATION:{target}\n"
        for index in range(duration // target):
            content += f"#EXTINF:{target},\npart-{index}.ts\n"
        (self.root / name).write_text(content + "#EXT-X-ENDLIST\n")

    def remux(self, command, check):
        self.assertTrue(check)
        self.assertEqual("0:v:0", command[command.index("-map") + 1])
        self.assertEqual("copy", command[command.index("-c:v") + 1])
        self.assertIn("-an", command)
        duration = int(command[command.index("-t") + 1])
        target = int(command[command.index("-hls_time") + 1])
        self.playlist(str(Path(command[-1]).relative_to(self.root)), target, duration)

    def test_generated_master_uses_aligned_video_not_the_long_adaptation_ladder(self):
        with patch.object(MEDIA.subprocess, "run", side_effect=self.remux) as run:
            MEDIA.build(self.root, "ffmpeg")
        self.assertEqual(3, run.call_count)
        MEDIA.validate(self.master)
        self.assertEqual((2, 90), MEDIA.timeline(self.root / "ladder/high.m3u8"))

    def test_old_mixed_durations_and_target_lengths_are_rejected(self):
        self.master.write_text(SCRIPT.with_name("track-choices-ladder.m3u8").read_text()
                               .replace("../choices/", "../ladder/"))
        with self.assertRaisesRegex(ValueError, "timeline"):
            MEDIA.validate(self.master)

    def test_audio_that_ends_early_is_rejected_even_if_target_lengths_match(self):
        with patch.object(MEDIA.subprocess, "run", side_effect=self.remux):
            MEDIA.build(self.root, "ffmpeg")
        self.playlist("sound/fr.m3u8", 4, 48)
        with self.assertRaisesRegex(ValueError, "timeline"):
            MEDIA.validate(self.master)


if __name__ == "__main__":
    unittest.main()
