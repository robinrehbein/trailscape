#!/usr/bin/env python3
"""Publish Trailscape's AABs to Google Play test tracks.

Used for the phone bundle (internal test and closed test) and optionally the
Wear OS bundle (the Wear form-factor tracks) in the same run. The file keeps
its historical name.

Requires PLAY_SERVICE_ACCOUNT_JSON and the Android Publisher API. The service
account should only have the app-level permission to release to test tracks.

All pending tracks share a single Google Play edit and a single commit by
default so each CI run consumes only 1 edit and 1 save against Play's daily
quotas. If a combined commit fails for a non-quota reason (for example, Google
rejecting a closed-test track), the script falls back to per-track commits so
the internal test is not held back. Quota errors abort immediately without
retrying or uploading additional bundles.
"""

import argparse
from dataclasses import dataclass
import json
import os
from pathlib import Path
import sys
from urllib.parse import quote


PACKAGE = "de.robinrehbein.trailscape"
API = f"https://androidpublisher.googleapis.com/androidpublisher/v3/applications/{PACKAGE}"
UPLOAD_API = f"https://androidpublisher.googleapis.com/upload/androidpublisher/v3/applications/{PACKAGE}"
SCOPE = "https://www.googleapis.com/auth/androidpublisher"

# Phone: the internal test plus the default closed test ("alpha").
DEFAULT_TRACKS = "internal|qa,alpha"
DEFAULT_WEAR_TRACKS = "wear:internal|wear:qa,wear:alpha"

# Wear OS codes are phone codes + 1000000 (wear/build.gradle.kts).
CODE_RANGE = 1_000_000


class PlayApiError(RuntimeError):
    """HTTP error returned by the Google Play Android Publisher API."""

    def __init__(self, status_code, method, body):
        self.status_code = status_code
        self.method = method
        self.body = body
        super().__init__(f"Google Play API {method} failed ({status_code}): {body}")

    @property
    def is_quota_error(self):
        if self.status_code == 429:
            return True
        if self.status_code == 403:
            lowered = self.body.lower()
            return "quota" in lowered or "ratelimit" in lowered or "rate limit" in lowered
        return False


@dataclass(frozen=True)
class BundleSpec:
    """One AAB and the Play tracks it targets."""

    bundle: Path
    targets: list[list[str]]
    expected_code: int
    code_offset: int
    release_name: str


def create_session(raw_credentials):
    """Build an authorized Google Play API session from service-account JSON."""
    from google.auth.transport.requests import AuthorizedSession
    from google.oauth2 import service_account

    credentials = service_account.Credentials.from_service_account_info(
        json.loads(raw_credentials), scopes=[SCOPE]
    )
    return AuthorizedSession(credentials)


def request(session, method, url, **kwargs):
    response = session.request(method, url, timeout=180, **kwargs)
    if not response.ok:
        raise PlayApiError(response.status_code, method, response.text[:1200])
    return response.json() if response.content else {}


def parse_tracks(spec):
    """"a|b,c" -> [["a", "b"], ["c"]]: targets, each with alternative names.

    Google documents the internal test as "qa" while the API has long accepted
    "internal"; form-factor tracks carry a prefix ("wear:"). Alternatives let
    the workflow name what it means and the script pick what the app has.
    """
    targets = []
    for part in spec.split(","):
        names = [name.strip() for name in part.split("|") if name.strip()]
        if names:
            targets.append(names)
    return targets


def pick_track(alternatives, existing):
    """Returns the app's own spelling of the first matching track.

    Custom track names keep the case they were created with in the Play
    Console (e.g. "wear:Alpha"), so the match ignores case.
    """
    by_lower = {name.lower(): name for name in existing}
    for name in alternatives:
        if name in existing:
            return name
        if name.lower() in by_lower:
            return by_lower[name.lower()]
    return None


def track_codes(track, code_offset):
    """Version codes of this bundle's kind (phone or Wear) on the track.

    A track can list the other form factor's codes too (seen: phone "alpha"
    listing the Wear code 1002272), and those must not count as newer.
    """
    codes = [
        int(code)
        for release in track.get("releases", [])
        for code in release.get("versionCodes", [])
    ]
    return [code for code in codes if code_offset <= code < code_offset + CODE_RANGE]


def _delete_edit(session, edit_id):
    if not edit_id:
        return
    try:
        session.delete(f"{API}/edits/{edit_id}", timeout=30)
    except Exception as exc:
        print(f"Warning: could not clean up Play edit {edit_id}: {exc}")


def _ensure_bundle_uploaded(session, edit_id, bundle, expected_code, known_codes):
    """Upload bundle to edit if its versionCode is not already known to Play."""
    if expected_code in known_codes:
        return
    with bundle.open("rb") as handle:
        uploaded = request(
            session,
            "POST",
            f"{UPLOAD_API}/edits/{edit_id}/bundles?uploadType=media",
            data=handle,
            headers={"Content-Type": "application/octet-stream"},
        )
    actual_code = int(uploaded["versionCode"])
    if actual_code != expected_code:
        raise RuntimeError(f"Bundle versionCode {actual_code} differs from expected {expected_code}")
    known_codes.add(expected_code)


def _put_track(session, edit_id, track_name, expected_code, release_name, notes):
    track_url = f"{API}/edits/{edit_id}/tracks/{quote(track_name, safe='')}"
    release = {
        "track": track_name,
        "releases": [{
            "name": release_name,
            "versionCodes": [str(expected_code)],
            "status": "completed",
            "releaseNotes": [{"language": "de-DE", "text": notes[:500]}],
        }],
    }
    request(session, "PUT", track_url, json=release)


def _publish_single_track(session, spec, track_name, notes):
    """Publish a single track in its own edit and commit (fallback path)."""
    edit_id = request(session, "POST", f"{API}/edits", json={})["id"]
    committed = False
    try:
        track_url = f"{API}/edits/{edit_id}/tracks/{quote(track_name, safe='')}"
        current_codes = track_codes(request(session, "GET", track_url), spec.code_offset)
        if current_codes and max(current_codes) >= spec.expected_code:
            return f"{track_name}: already has versionCode {max(current_codes)}; skipped {spec.expected_code}."

        known = request(session, "GET", f"{API}/edits/{edit_id}/bundles")
        known_codes = {int(item["versionCode"]) for item in known.get("bundles", [])}
        _ensure_bundle_uploaded(session, edit_id, spec.bundle, spec.expected_code, known_codes)
        _put_track(session, edit_id, track_name, spec.expected_code, spec.release_name, notes)
        # No changesInReviewBehavior: the default cancels a review that is
        # still running and submits everything. With ERROR_IF_IN_REVIEW the
        # next merge would fail while Google still reviews the closed test of
        # the previous one.
        request(session, "POST", f"{API}/edits/{edit_id}:commit")
        committed = True
        return f"{track_name}: published {spec.release_name} ({spec.expected_code})."
    finally:
        if not committed:
            _delete_edit(session, edit_id)


def _is_quota_exception(exc):
    return isinstance(exc, PlayApiError) and exc.is_quota_error


def publish_specs(session, specs, notes):
    """Publish all BundleSpecs using a single edit & commit when possible.

    Returns the number of failed target tracks.
    """
    edit_id = request(session, "POST", f"{API}/edits", json={})["id"]
    committed = False
    failures = 0
    try:
        listed = request(session, "GET", f"{API}/edits/{edit_id}/tracks")
        tracks_list = listed.get("tracks", [])
        tracks_by_name = {item["track"]: item for item in tracks_list}
        print(f"Tracks of this app: {', '.join(tracks_by_name) or '(none)'}")

        pending_by_spec = []
        for spec in specs:
            spec_tracks = []
            for alternatives in spec.targets:
                wanted = " or ".join(alternatives)
                track_name = pick_track(alternatives, tracks_by_name)
                if track_name is None:
                    failures += 1
                    print(f"ERROR {wanted}: no such track. Create it in the Play Console or adjust --tracks.")
                    continue
                current_codes = track_codes(tracks_by_name[track_name], spec.code_offset)
                if current_codes and max(current_codes) >= spec.expected_code:
                    print(
                        f"{track_name}: already has versionCode {max(current_codes)}; "
                        f"skipped {spec.expected_code}."
                    )
                    continue
                spec_tracks.append(track_name)
            if spec_tracks:
                pending_by_spec.append((spec, spec_tracks))

        if not pending_by_spec:
            return failures

        known = request(session, "GET", f"{API}/edits/{edit_id}/bundles")
        known_codes = {int(item["versionCode"]) for item in known.get("bundles", [])}

        staged = []
        aborted_by_quota = False
        for spec_idx, (spec, spec_tracks) in enumerate(pending_by_spec):
            if aborted_by_quota:
                failures += len(spec_tracks)
                continue
            try:
                _ensure_bundle_uploaded(session, edit_id, spec.bundle, spec.expected_code, known_codes)
            except Exception as exc:
                failures += len(spec_tracks)
                print(f"ERROR {', '.join(spec_tracks)}: {exc}")
                if _is_quota_exception(exc):
                    aborted_by_quota = True
                continue

            for track_idx, track_name in enumerate(spec_tracks):
                try:
                    _put_track(session, edit_id, track_name, spec.expected_code, spec.release_name, notes)
                    staged.append((spec, track_name))
                except Exception as exc:
                    print(f"ERROR {track_name}: {exc}")
                    if _is_quota_exception(exc):
                        aborted_by_quota = True
                        failures += len(spec_tracks) - track_idx
                        break
                    failures += 1

        if aborted_by_quota or not staged:
            return failures

        try:
            # No changesInReviewBehavior: see comment in _publish_single_track.
            request(session, "POST", f"{API}/edits/{edit_id}:commit")
            committed = True
            for spec, track_name in staged:
                print(f"{track_name}: published {spec.release_name} ({spec.expected_code}).")
            return failures
        except Exception as exc:
            if _is_quota_exception(exc) or len(staged) == 1:
                failures += len(staged)
                label = staged[0][1] if len(staged) == 1 else ", ".join(t for _, t in staged)
                print(f"ERROR {label}: {exc}")
                return failures
            print(f"Combined Play commit failed ({exc}); retrying {len(staged)} tracks individually.")

        # Close the combined edit before opening per-track fallback edits.
        _delete_edit(session, edit_id)
        edit_id = None

        for idx, (spec, track_name) in enumerate(staged):
            try:
                print(_publish_single_track(session, spec, track_name, notes))
            except Exception as exc:
                print(f"ERROR {track_name}: {exc}")
                if _is_quota_exception(exc):
                    failures += len(staged) - idx
                    break
                failures += 1
        return failures
    finally:
        if not committed and edit_id:
            _delete_edit(session, edit_id)


def publish(session, bundle, targets, expected_code, code_offset, release_name, notes):
    """Publishes a single bundle to every target; returns the number of failed targets."""
    spec = BundleSpec(
        bundle=bundle,
        targets=targets,
        expected_code=expected_code,
        code_offset=code_offset,
        release_name=release_name,
    )
    return publish_specs(session, [spec], notes)


def build_specs(args):
    """Build BundleSpec list from parsed CLI arguments."""
    specs = [
        BundleSpec(
            bundle=args.bundle,
            targets=parse_tracks(args.tracks),
            expected_code=args.run_number + 2000 + args.code_offset,
            code_offset=args.code_offset,
            release_name=f"{args.label} 2.0.{args.run_number}",
        )
    ]
    if args.wear_bundle is not None:
        specs.append(
            BundleSpec(
                bundle=args.wear_bundle,
                targets=parse_tracks(args.wear_tracks),
                expected_code=args.run_number + 2000 + args.wear_code_offset,
                code_offset=args.wear_code_offset,
                release_name=f"{args.wear_label} 2.0.{args.run_number}",
            )
        )
    return specs


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("bundle", type=Path)
    parser.add_argument("--run-number", type=int, required=True)
    parser.add_argument("--notes", required=True)
    parser.add_argument(
        "--tracks",
        default=DEFAULT_TRACKS,
        help='Comma-separated targets, alternatives with "|". Default: %(default)s',
    )
    parser.add_argument(
        "--code-offset",
        type=int,
        default=0,
        help="Added to 2000 + run number; the Wear OS bundle uses 1000000 (wear/build.gradle.kts).",
    )
    parser.add_argument("--label", default="Trailscape", help="Prefix of the release name.")
    parser.add_argument(
        "--wear-bundle",
        type=Path,
        default=None,
        help="Optional Wear OS bundle to publish in the same Play edit.",
    )
    parser.add_argument(
        "--wear-tracks",
        default=DEFAULT_WEAR_TRACKS,
        help='Comma-separated Wear OS targets, alternatives with "|". Default: %(default)s',
    )
    parser.add_argument(
        "--wear-code-offset",
        type=int,
        default=CODE_RANGE,
        help="Added to 2000 + run number for --wear-bundle. Default: %(default)s",
    )
    parser.add_argument("--wear-label", default="Trailscape Wear", help="Prefix of the Wear OS release name.")
    args = parser.parse_args()

    if not args.bundle.is_file():
        parser.error(f"Bundle missing: {args.bundle}")
    if args.wear_bundle is not None and not args.wear_bundle.is_file():
        parser.error(f"Wear bundle missing: {args.wear_bundle}")
    if args.run_number <= 0:
        parser.error("--run-number must be positive")
    specs = build_specs(args)
    for spec in specs:
        if not spec.targets:
            parser.error("track specification names no track")
    raw_credentials = os.environ.get("PLAY_SERVICE_ACCOUNT_JSON", "")
    if not raw_credentials:
        parser.error("PLAY_SERVICE_ACCOUNT_JSON is missing")

    session = create_session(raw_credentials)
    total_targets = sum(len(spec.targets) for spec in specs)
    try:
        failures = publish_specs(session, specs, args.notes)
    except PlayApiError as exc:
        sys.exit(f"Play publish aborted: {exc}")
    if failures:
        sys.exit(f"{failures} of {total_targets} Play tracks failed.")


if __name__ == "__main__":
    main()
