#!/usr/bin/env python3
"""Unit tests for tool/publish_play_internal.py (no network or Gradle required)."""

import json
from pathlib import Path
import sys
import tempfile
import unittest
from urllib.parse import unquote

sys.path.insert(0, str(Path(__file__).resolve().parent))
import publish_play_internal as pub  # noqa: E402


class FakeResponse:
    def __init__(self, status_code=200, payload=None, text=None):
        self.status_code = status_code
        self.ok = 200 <= status_code < 300
        if payload is not None:
            raw = json.dumps(payload)
            self.content = raw.encode("utf-8")
            self.text = raw
            self._payload = payload
        else:
            raw = text or ""
            self.content = raw.encode("utf-8")
            self.text = raw
            self._payload = None

    def json(self):
        return self._payload


class FakePlaySession:
    """In-memory mock of the Google Play Android Publisher v3 Edits API."""

    def __init__(self, tracks, known_bundles=None, commit_errors=None, edit_create_error=None):
        self.tracks = tracks
        self.known_bundles = set(known_bundles or [])
        self.commit_errors = list(commit_errors or [])
        self.edit_create_error = edit_create_error
        self.calls = []
        self.edits_created = 0
        self.edits_committed = 0
        self.edits_deleted = 0
        self.uploads = []
        self.puts = []
        self._staged_bundles = {}
        self._staged_tracks = {}

    def request(self, method, url, timeout=180, **kwargs):
        self.calls.append((method, url))
        if method == "POST" and url == f"{pub.API}/edits":
            if self.edit_create_error is not None:
                return self.edit_create_error
            self.edits_created += 1
            edit_id = f"edit-{self.edits_created}"
            self._staged_bundles[edit_id] = set(self.known_bundles)
            self._staged_tracks[edit_id] = {}
            return FakeResponse(200, {"id": edit_id})

        if method == "GET" and url.endswith("/tracks"):
            return FakeResponse(200, {"tracks": self.tracks})

        if method == "GET" and "/tracks/" in url:
            track_name = unquote(url.split("/tracks/")[-1])
            for item in self.tracks:
                if item["track"].lower() == track_name.lower() or item["track"] == track_name:
                    return FakeResponse(200, item)
            return FakeResponse(404, text="track not found")

        if method == "GET" and url.endswith("/bundles"):
            edit_id = url.split("/edits/")[1].split("/")[0]
            bundles = [{"versionCode": code} for code in sorted(self._staged_bundles[edit_id])]
            return FakeResponse(200, {"bundles": bundles})

        if method == "POST" and "/bundles?uploadType=media" in url:
            edit_id = url.split("/edits/")[1].split("/")[0]
            data = kwargs["data"].read()
            code = int(data.decode("utf-8"))
            self.uploads.append((edit_id, code))
            self._staged_bundles[edit_id].add(code)
            return FakeResponse(200, {"versionCode": code})

        if method == "PUT" and "/tracks/" in url:
            edit_id = url.split("/edits/")[1].split("/")[0]
            payload = kwargs["json"]
            track_name = payload["track"]
            self.puts.append((edit_id, track_name, payload))
            self._staged_tracks[edit_id][track_name] = payload
            return FakeResponse(200, payload)

        if method == "POST" and url.endswith(":commit"):
            edit_id = url.split("/edits/")[1].split(":")[0]
            if self.commit_errors:
                err = self.commit_errors.pop(0)
                if callable(err):
                    resp = err(edit_id, self._staged_tracks[edit_id])
                    if resp is not None:
                        return resp
                elif err is not None:
                    return err
            self.edits_committed += 1
            self.known_bundles |= self._staged_bundles[edit_id]
            return FakeResponse(200, {"id": edit_id})

        raise AssertionError(f"Unexpected request: {method} {url}")

    def delete(self, url, timeout=30):
        self.calls.append(("DELETE", url))
        self.edits_deleted += 1
        return FakeResponse(204)


class PublishPlayInternalTest(unittest.TestCase):
    def setUp(self):
        self._tmp = tempfile.TemporaryDirectory()
        tmp_dir = Path(self._tmp.name)
        self.phone_aab = tmp_dir / "app-release.aab"
        self.wear_aab = tmp_dir / "wear-release.aab"
        self.phone_aab.write_text("2780", encoding="utf-8")
        self.wear_aab.write_text("1002780", encoding="utf-8")
        self.specs = [
            pub.BundleSpec(
                bundle=self.phone_aab,
                targets=pub.parse_tracks(pub.DEFAULT_TRACKS),
                expected_code=2780,
                code_offset=0,
                release_name="Trailscape 2.0.780",
            ),
            pub.BundleSpec(
                bundle=self.wear_aab,
                targets=pub.parse_tracks(pub.DEFAULT_WEAR_TRACKS),
                expected_code=1002780,
                code_offset=pub.CODE_RANGE,
                release_name="Trailscape Wear 2.0.780",
            ),
        ]

    def tearDown(self):
        self._tmp.cleanup()

    def test_single_edit_and_single_commit_for_phone_and_wear(self):
        session = FakePlaySession(
            tracks=[
                {"track": "internal", "releases": [{"versionCodes": ["2778"]}]},
                {"track": "alpha", "releases": [{"versionCodes": ["2778", "1002272"]}]},
                {"track": "wear:internal", "releases": [{"versionCodes": ["1002778"]}]},
                {"track": "wear:Alpha", "releases": [{"versionCodes": ["1002778"]}]},
            ]
        )

        failures = pub.publish_specs(session, self.specs, "Version 2.0.780: Fix")

        self.assertEqual(failures, 0)
        self.assertEqual(session.edits_created, 1)
        self.assertEqual(session.edits_committed, 1)
        self.assertEqual(session.edits_deleted, 0)
        self.assertEqual([code for _, code in session.uploads], [2780, 1002780])
        self.assertEqual(
            [track for _, track, _ in session.puts],
            ["internal", "alpha", "wear:internal", "wear:Alpha"],
        )

    def test_skips_when_newer_version_already_published_with_zero_commits(self):
        session = FakePlaySession(
            tracks=[
                {"track": "internal", "releases": [{"versionCodes": ["2782"]}]},
                {"track": "alpha", "releases": [{"versionCodes": ["2782"]}]},
                {"track": "wear:internal", "releases": [{"versionCodes": ["1002782"]}]},
                {"track": "wear:Alpha", "releases": [{"versionCodes": ["1002782"]}]},
            ]
        )

        failures = pub.publish_specs(session, self.specs, "Version 2.0.780: Older")

        self.assertEqual(failures, 0)
        self.assertEqual(session.edits_created, 1)
        self.assertEqual(session.edits_committed, 0)
        self.assertEqual(session.edits_deleted, 1)
        self.assertEqual(session.uploads, [])

    def test_quota_error_on_commit_aborts_without_fallback_or_reupload(self):
        quota_403 = FakeResponse(
            403,
            payload={
                "error": {
                    "code": 403,
                    "message": "Daily save quota exceeded.",
                    "status": "PERMISSION_DENIED",
                }
            },
        )
        session = FakePlaySession(
            tracks=[
                {"track": "internal", "releases": [{"versionCodes": ["2778"]}]},
                {"track": "alpha", "releases": [{"versionCodes": ["2778"]}]},
                {"track": "wear:internal", "releases": [{"versionCodes": ["1002778"]}]},
                {"track": "wear:Alpha", "releases": [{"versionCodes": ["1002778"]}]},
            ],
            commit_errors=[quota_403],
        )

        failures = pub.publish_specs(session, self.specs, "Version 2.0.780: Fix")

        self.assertEqual(failures, 4)
        self.assertEqual(session.edits_created, 1)
        self.assertEqual(session.edits_committed, 0)
        self.assertEqual(session.edits_deleted, 1)
        self.assertEqual(len(session.uploads), 2)

    def test_non_quota_commit_failure_falls_back_to_per_track_commits(self):
        def reject_alpha(_edit_id, staged_tracks):
            if "alpha" in staged_tracks:
                return FakeResponse(400, text="Closed track alpha in review error")
            return None

        session = FakePlaySession(
            tracks=[
                {"track": "internal", "releases": [{"versionCodes": ["2778"]}]},
                {"track": "alpha", "releases": [{"versionCodes": ["2778"]}]},
                {"track": "wear:internal", "releases": [{"versionCodes": ["1002778"]}]},
                {"track": "wear:Alpha", "releases": [{"versionCodes": ["1002778"]}]},
            ],
            commit_errors=[reject_alpha, None, reject_alpha, None, None],
        )

        failures = pub.publish_specs(session, self.specs, "Version 2.0.780: Fix")

        self.assertEqual(failures, 1)
        # 1 combined edit + 4 fallback edits
        self.assertEqual(session.edits_created, 5)
        # internal, wear:internal, wear:Alpha succeed; alpha fails
        self.assertEqual(session.edits_committed, 3)

    def test_edit_creation_quota_error_raises_immediately(self):
        quota_403 = FakeResponse(
            403,
            payload={
                "error": {
                    "code": 403,
                    "message": "Daily edit creation quota exceeded.",
                    "status": "PERMISSION_DENIED",
                }
            },
        )
        session = FakePlaySession(tracks=[], edit_create_error=quota_403)

        with self.assertRaises(pub.PlayApiError) as ctx:
            pub.publish_specs(session, self.specs, "Version 2.0.780: Fix")

        self.assertTrue(ctx.exception.is_quota_error)
        self.assertEqual(len(session.calls), 1)


if __name__ == "__main__":
    unittest.main()
