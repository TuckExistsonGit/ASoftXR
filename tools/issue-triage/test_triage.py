"""Tests for triage.py and backfill.py. Run from this folder:  python -m unittest"""
import datetime as dt
import os
import sys
import unittest

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import backfill  # noqa: E402
import triage  # noqa: E402

UTC = dt.timezone.utc
NOW = dt.datetime(2026, 12, 16, 12, 0, tzinfo=UTC)


def marker(kind="crash", system="ios27", mode="rootless", app="0.1.9.3", sig="0123456789ab", zip_req=False):
    return "<!-- asoft-report v1 kind=%s system=%s mode=%s app=%s sig=%s%s -->" % (
        kind, system, mode, app, sig, " zip-req" if zip_req else "")


BODY_OK = "## Description\nIt closed by itself.\n\n## Error lines\n```\npanic(cpu 2)\n```\n\n"
BODY_EMPTY = "## Description\n\n\n## Error lines\n```\n```\n\n"
ZIP_NEW = "https://github.com/user-attachments/files/12345678/asoftware-logs-1.zip"
ZIP_OLD = "https://github.com/alpersamur3/asoft-ios-android/files/987654/asoftware-logs-1.zip"


def issue(body, number=10, author="alice", created=NOW - dt.timedelta(hours=1), labels=(), state="open"):
    return {"number": number, "body": body, "user": {"login": author}, "state": state,
            "created_at": created.isoformat().replace("+00:00", "Z"), "labels": [{"name": l} for l in labels]}


def comment(body, author="alice", at=NOW):
    return {"body": body, "user": {"login": author}, "created_at": at.isoformat().replace("+00:00", "Z")}


class MarkerTests(unittest.TestCase):
    def test_good(self):
        m = triage.parse_marker("text\n" + marker(zip_req=True))
        self.assertEqual(m, {"kind": "crash", "system": "ios27", "mode": "rootless", "app": "0.1.9.3",
                             "sig": "0123456789ab", "zip_req": True})

    def test_without_zip_req(self):
        self.assertFalse(triage.parse_marker(marker())["zip_req"])

    def test_dash_sig_and_none_values(self):
        m = triage.parse_marker(marker(kind="works", system="none", mode="none", sig="-"))
        self.assertEqual((m["system"], m["mode"], m["sig"]), ("none", "none", "-"))

    def test_missing(self):
        self.assertIsNone(triage.parse_marker("just a report"))
        self.assertIsNone(triage.parse_marker(None))
        self.assertIsNone(triage.parse_marker("<!-- something else kind=crash -->"))

    def test_malformed(self):
        self.assertIsNone(triage.parse_marker("<!-- asoft-report v1 kind=bogus -->"))
        self.assertIsNone(triage.parse_marker("<!-- asoft-report v1 kind=crash system=ios99 -->"))
        self.assertIsNone(triage.parse_marker("<!-- asoft-report v1 kind=crash sig=ABCDEF012345 -->"))
        self.assertIsNone(triage.parse_marker("<!-- asoft-report v1 kind=crash sig=abc -->"))
        self.assertIsNone(triage.parse_marker("<!-- asoft-report v2 kind=crash -->"))
        self.assertIsNone(triage.parse_marker("<!-- asoft-report v1 system=ios27 -->"))

    def test_unknown_keys_ignored(self):
        m = triage.parse_marker("<!-- asoft-report v1 kind=app future=x system=macos mode=rooted app=0.2.0 sig=- -->")
        self.assertEqual((m["kind"], m["system"], m["app"]), ("app", "macos", "0.2.0"))

    def test_extra_whitespace(self):
        m = triage.parse_marker("<!--   asoft-report   v1   kind=setup   zip-req   -->")
        self.assertTrue(m["zip_req"])


FIXTURES = os.path.join(os.path.dirname(os.path.abspath(__file__)), "fixtures", "markers.txt")


def fixture_lines(prefix):
    with open(FIXTURES, encoding="utf-8") as f:
        return [l.rstrip("\n")[len(prefix) + 1:] for l in f if l.startswith(prefix + " ")]


def quote(text):
    """The description as the app writes it (ReportDescription.markdown): a blockquote under the heading."""
    return "## Description\n\n" + "".join(("> " + l if l.strip() else ">") + "\n" for l in text.split("\n")) + "\n"


class SharedFixtureTests(unittest.TestCase):
    """fixtures/markers.txt is also read by the app's ReportMarkerTest, which rebuilds each ok line with ReportMarker.line."""

    def test_ok_lines_parse_to_their_own_fields(self):
        lines = fixture_lines("ok")
        self.assertGreaterEqual(len(lines), 10)
        for line in lines:
            m = triage.parse_marker("text\n\n" + line + "\n")
            self.assertIsNotNone(m, line)
            fields = dict(t.split("=", 1) for t in line.split() if "=" in t)
            self.assertEqual(m["kind"], fields["kind"], line)
            self.assertEqual(m["system"], fields["system"], line)
            self.assertEqual(m["mode"], fields["mode"], line)
            self.assertEqual(m["app"], "" if fields["app"] == "unknown" else fields["app"], line)
            self.assertEqual(m["sig"], fields["sig"], line)
            self.assertEqual(m["zip_req"], " zip-req" in line, line)

    def test_bad_lines_are_rejected(self):
        lines = fixture_lines("bad")
        self.assertGreaterEqual(len(lines), 6)
        for line in lines:
            self.assertIsNone(triage.parse_marker(line), line)

    def test_every_kind_system_and_mode_is_in_the_fixture(self):
        text = "\n".join(fixture_lines("ok"))
        for kind in triage.KINDS:
            self.assertIn("kind=" + kind + " ", text)
        for system in triage.SYSTEMS + ("none",):
            self.assertIn("system=" + system + " ", text)
        for mode in triage.MODES + ("none",):
            self.assertIn("mode=" + mode + " ", text)


class NewKindTests(unittest.TestCase):
    def test_labels_exist_for_the_new_kinds(self):
        for kind in ("port", "port-status", "rooted"):
            self.assertIn("report:" + kind, triage.LABELS)
            m = triage.parse_marker("## Description\n\n\n" + marker(kind=kind, system="none", mode="rooted", sig="-"))
            self.assertEqual(triage.marker_labels(m)[0], "report:" + kind)

    def test_no_needs_info_for_them_nor_for_works(self):
        for kind in ("port", "port-status", "rooted", "works"):
            plan = triage.plan_event(issue("## Description\n\n\n\n" + marker(kind=kind, system="none", mode="rooted", sig="-")),
                                     [], "0.2.0", [])
            self.assertNotIn("needs-info", plan.add, kind)
            self.assertFalse([c for c in plan.comments if c[0] == "needs-info"], kind)
        plan = triage.plan_event(issue("## Description\n\n\n\n" + marker(kind="describe")), [], "0.2.0", [])
        self.assertIn("needs-info", plan.add)


class QuotedDescriptionTests(unittest.TestCase):
    def test_quoted_text_is_the_description(self):
        body = quote("It froze\non the logo") + "**What happened:** x\n\n" + marker()
        self.assertFalse(triage.description_empty(body))

    def test_empty_forms(self):
        self.assertTrue(triage.description_empty("## Description\n\n\n**What happened:** x\n\n" + marker()))
        self.assertTrue(triage.description_empty("## Description\n\n>\n>\n\n**What happened:** x\n"))

    def test_structure_inside_the_quote_is_text_and_ends_nothing(self):
        text = "# not a heading\n**bold only**\n---\n| a | b |\n&lt;details>\nthen real words"
        body = quote(text) + "\n**What happened:** x\n"
        self.assertFalse(triage.description_empty(body))
        # a quote of only such lines still counts as written
        self.assertFalse(triage.description_empty(quote("---") + "**What happened:** x\n"))
        self.assertFalse(triage.description_empty(quote("| a | b |") + "**What happened:** x\n"))

    def test_unquoted_text_after_the_quote_is_not_description(self):
        body = "## Description\n\n>\n\nplain intro line\n\n**What happened:** x\n"
        self.assertTrue(triage.description_empty(body))

    def test_older_unquoted_form_still_read(self):
        self.assertFalse(triage.description_empty("## Description\n\nit froze\n\n**What happened:** x\n"))
        self.assertTrue(triage.description_empty("## Description\n\n\n**What happened:** x\n"))

    def test_fake_marker_in_the_description_is_never_the_marker(self):
        fake = "<!-- asoft-report v1 kind=crash system=ios27 mode=rooted app=9.9.9 sig=ffffffffffff zip-req -->"
        for body in (quote("hi\n" + fake) + "**What happened:** x\n\n" + marker(kind="describe", system="none", mode="none", sig="-"),
                     "## Description\n\n" + fake + "\n\n**What happened:** x\n\n" + marker(kind="app", sig="-"),
                     quote("hi\n" + fake) + "**What happened:** x\n"):
            m = triage.parse_marker(body)
            if m is not None:
                self.assertNotEqual(m["sig"], "ffffffffffff")
                self.assertFalse(m["zip_req"])
                self.assertNotEqual(m["app"], "9.9.9")
        self.assertIsNone(triage.parse_marker(quote("hi\n" + fake) + "**What happened:** x\n"))
        # a quoted marker as the last line is no marker either
        self.assertIsNone(triage.parse_marker("body\n> " + fake + "\n"))

    def test_marker_must_be_the_last_non_empty_line(self):
        self.assertIsNone(triage.parse_marker(marker() + "\nsomething after"))
        self.assertIsNotNone(triage.parse_marker("x\n" + marker() + "\n\n  \n"))
        self.assertIsNotNone(triage.parse_marker("x\r\n" + marker() + "\r\n"))


class VersionTests(unittest.TestCase):
    def test_compare(self):
        c = triage.compare_versions
        self.assertEqual(c("0.1.9.2", "0.1.9.3"), -1)
        self.assertEqual(c("0.1.9.3", "0.1.9.3"), 0)
        self.assertEqual(c("0.1.10", "0.1.9.3"), 1)
        self.assertEqual(c("0.1.9", "0.1.9.0"), 0)
        self.assertEqual(c("0.2", "0.1.9.3"), 1)
        self.assertIsNone(c("x", "0.1"))

    def test_suffix_dropped(self):
        self.assertEqual(triage.version_tuple("0.1.9.2-sysmem976"), (0, 1, 9, 2))
        self.assertEqual(triage.version_tuple("v0.1.9"), (0, 1, 9))

    def test_latest_from_real_looking_list(self):
        rels = [
            {"tag_name": "v0.1.9.3"}, {"tag_name": "test-976-sysmem", "prerelease": True},
            {"tag_name": "v0.1.9.2"}, {"tag_name": "hosted27-kit-24A446-d7368375"},
            {"tag_name": "v0.1.6-mali1", "prerelease": True}, {"tag_name": "v0.1.10"},
            {"tag_name": "win-v0.3.1"}, {"tag_name": "v0.1.99", "draft": True},
        ]
        self.assertEqual(triage.latest_release_version(rels), "0.1.10")

    def test_latest_none(self):
        self.assertIsNone(triage.latest_release_version([{"tag_name": "kit-1"}]))

    def test_is_old(self):
        self.assertTrue(triage.is_old_version("0.1.9.2", "0.1.9.3"))
        self.assertFalse(triage.is_old_version("0.1.9.3", "0.1.9.3"))
        self.assertFalse(triage.is_old_version("0.2.0", "0.1.9.3"))
        self.assertFalse(triage.is_old_version("", "0.1.9.3"))
        self.assertFalse(triage.is_old_version("0.1.0", None))


class ZipTests(unittest.TestCase):
    def test_both_forms(self):
        self.assertTrue(triage.has_zip("see " + ZIP_NEW))
        self.assertTrue(triage.has_zip("[logs.zip](%s)" % ZIP_OLD))

    def test_non_zip_attachment(self):
        self.assertFalse(triage.has_zip("https://github.com/user-attachments/files/123/log.txt"))
        self.assertFalse(triage.has_zip("https://github.com/user-attachments/assets/abc-def"))
        self.assertFalse(triage.has_zip("https://example.com/files/123/logs.zip"))
        self.assertFalse(triage.has_zip("https://github.com/user-attachments/files/123/logs.zip.txt"))

    def test_case_and_end_of_text(self):
        self.assertTrue(triage.has_zip("https://github.com/user-attachments/files/1/A.ZIP"))

    def test_in_body(self):
        self.assertTrue(triage.zip_present(issue(BODY_OK + ZIP_NEW), []))

    def test_author_comment_counts(self):
        self.assertTrue(triage.zip_present(issue(BODY_OK), [comment(ZIP_OLD, "alice")]))
        self.assertTrue(triage.zip_present(issue(BODY_OK), [comment(ZIP_OLD, "ALICE")]))

    def test_other_commenter_does_not_count(self):
        self.assertFalse(triage.zip_present(issue(BODY_OK), [comment(ZIP_NEW, "bob")]))

    def test_non_zip_comment(self):
        self.assertFalse(triage.zip_present(issue(BODY_OK), [comment("https://github.com/user-attachments/files/1/x.log")]))


class DescriptionTests(unittest.TestCase):
    def test_filled(self):
        self.assertFalse(triage.description_empty(BODY_OK))

    def test_empty(self):
        self.assertTrue(triage.description_empty(BODY_EMPTY))

    def test_variants_of_heading(self):
        for head in ("# Description", "### Description", "**Description**", "**Description:**", "Description", "Description:"):
            self.assertTrue(triage.description_empty("%s\n\n\n**Cause:**\n```\nx\n```\n" % head), head)
            self.assertFalse(triage.description_empty("%s\nit crashed\n\n**Cause:**\n" % head), head)

    def test_placeholder_and_comment_lines_are_empty(self):
        self.assertTrue(triage.description_empty("## Description\n<!-- write here -->\n_No response_\n\n## Error lines\n"))

    def test_text_on_the_heading_line(self):
        self.assertFalse(triage.description_empty("**Description:** it froze\n\n## Error lines\n"))

    def test_table_ends_the_section(self):
        self.assertTrue(triage.description_empty("## Description\n\n| App | 0.1.9.3 |\n|---|---|\n"))

    def test_older_prompt_line(self):
        self.assertTrue(triage.description_empty(
            "**What were you doing, and what went wrong?** (one short sentence helps most)\n\n\n**What happened:** x\n"))
        self.assertFalse(triage.description_empty(
            "**What were you doing, and what went wrong?** (one short sentence helps most)\n\nHeart rate\n\n**What happened:** x\n"))

    def test_no_section_cannot_be_judged(self):
        self.assertFalse(triage.description_empty("Some report without headings"))
        self.assertFalse(triage.description_empty(""))

    def test_marker_is_not_text(self):
        self.assertTrue(triage.description_empty("## Description\n" + marker()))

    def test_error_lines(self):
        self.assertTrue(triage.has_error_lines(BODY_OK))
        self.assertFalse(triage.has_error_lines(BODY_EMPTY))
        self.assertFalse(triage.has_error_lines("## Description\nx\n"))
        self.assertTrue(triage.has_error_lines("**Error lines**\n```\nE boom\n```\n"))
        self.assertTrue(triage.has_error_lines("**Cause:**\n```\nboom\n```\n"))


class EventPlanTests(unittest.TestCase):
    def plan(self, body, comments=(), labels=(), latest="0.1.9.3", others=(), **kw):
        return triage.plan_event(issue(body, labels=labels, **kw), list(comments), latest, list(others), NOW)

    def test_no_marker_does_nothing(self):
        self.assertTrue(self.plan(BODY_EMPTY).empty())

    def test_labels_from_marker(self):
        p = self.plan(BODY_OK + marker())
        self.assertEqual(p.add, ["report:crash", "sys:ios27", "mode:rootless", "app:0.1.9.3"])
        self.assertEqual(p.comments, [])

    def test_none_values_give_no_label(self):
        p = self.plan(BODY_OK + marker(kind="app", system="none", mode="none", app="0.1.9.3"))
        self.assertEqual(p.add, ["report:app", "app:0.1.9.3"])

    def test_existing_labels_are_not_added_again(self):
        p = self.plan(BODY_OK + marker(), labels=("report:crash", "sys:ios27", "mode:rootless", "app:0.1.9.3"))
        self.assertTrue(p.empty())

    def test_old_version_once(self):
        body = BODY_OK + marker(app="0.1.9.2")
        p = self.plan(body)
        self.assertIn("old-version", p.add)
        self.assertEqual([t for t, _ in p.comments], ["old-version"])
        self.assertIn("0.1.9.3", p.comments[0][1])
        self.assertIn("0.1.9.2", p.comments[0][1])
        again = self.plan(body, comments=[comment(p.comments[0][1], "github-actions[bot]")], labels=p.add)
        self.assertTrue(again.empty())

    def test_current_version_is_not_old(self):
        self.assertNotIn("old-version", self.plan(BODY_OK + marker(app="0.1.9.3")).add)

    def test_duplicate_names_oldest_open_issue(self):
        same = lambda n: issue(BODY_OK + marker(), number=n)
        other = issue(BODY_OK + marker(sig="ffffffffffff"), number=3)
        p = self.plan(BODY_OK + marker(), others=[same(40), same(12), other, same(10)])
        self.assertIn("duplicate?", p.add)
        self.assertIn("#12", p.comments[0][1])
        self.assertFalse(p.close)

    def test_duplicate_ignores_dash_sig_and_self(self):
        body = BODY_OK + marker(sig="-")
        p = self.plan(body, others=[issue(body, number=5)])
        self.assertNotIn("duplicate?", p.add)
        p2 = self.plan(BODY_OK + marker(), others=[issue(BODY_OK + marker(), number=10)])
        self.assertNotIn("duplicate?", p2.add)

    def test_needs_info(self):
        p = self.plan(BODY_EMPTY + marker())
        self.assertIn("needs-info", p.add)
        self.assertEqual([t for t, _ in p.comments], ["needs-info"])
        self.assertFalse(p.close)

    def test_needs_info_not_for_works(self):
        self.assertNotIn("needs-info", self.plan(BODY_EMPTY + marker(kind="works")).add)

    def test_needs_info_not_when_error_lines_exist(self):
        body = "## Description\n\n## Error lines\n```\nboom\n```\n" + marker()
        self.assertNotIn("needs-info", self.plan(body).add)

    def test_needs_info_removed_when_filled_in(self):
        tag_comment = comment(triage.with_tag("needs-info"), "github-actions[bot]")
        p = self.plan(BODY_OK + marker(), comments=[tag_comment], labels=("needs-info",))
        self.assertEqual(p.remove, ["needs-info"])

    def test_needs_info_set_by_hand_is_kept(self):
        p = self.plan(BODY_OK + marker(), labels=("needs-info",))
        self.assertEqual(p.remove, [])

    def test_zip_arrival_removes_label(self):
        body = BODY_OK + marker(zip_req=True)
        p = self.plan(body, comments=[comment(ZIP_NEW, "alice")], labels=("needs-zip",))
        self.assertEqual(p.remove, ["needs-zip"])

    def test_missing_zip_does_nothing_on_events(self):
        p = self.plan(BODY_OK + marker(zip_req=True), labels=())
        self.assertNotIn("needs-zip", p.add)
        self.assertEqual(p.remove, [])

    def test_zip_from_other_user_keeps_label(self):
        p = self.plan(BODY_OK + marker(zip_req=True), comments=[comment(ZIP_NEW, "bob")], labels=("needs-zip",))
        self.assertEqual(p.remove, [])

    def test_pull_request_ignored(self):
        i = issue(BODY_OK + marker())
        i["pull_request"] = {}
        self.assertTrue(triage.plan_event(i, [], "0.1.9.3", [], NOW).empty())


class SchedulePlanTests(unittest.TestCase):
    BODY = BODY_OK + marker(zip_req=True)

    def plan(self, comments=(), labels=(), created=NOW - dt.timedelta(minutes=11), body=None, now=NOW):
        return triage.plan_schedule(issue(body or self.BODY, created=created, labels=labels), list(comments), now)

    def test_ten_minute_rule(self):
        self.assertTrue(self.plan(created=NOW - dt.timedelta(minutes=9, seconds=59)).empty())
        p = self.plan(created=NOW - dt.timedelta(minutes=10))
        self.assertEqual(p.add, ["needs-zip"])
        self.assertEqual([t for t, _ in p.comments], ["needs-zip"])
        self.assertIn("3 days", p.comments[0][1])

    def test_no_marker_or_no_zip_req(self):
        self.assertTrue(self.plan(body=BODY_OK).empty())
        self.assertTrue(self.plan(body=BODY_OK + marker()).empty())

    def test_zip_present_before_reminder(self):
        self.assertTrue(self.plan(comments=[comment(ZIP_NEW)]).empty())

    def test_zip_arrives_after_reminder(self):
        rem = comment(triage.with_tag("needs-zip"), "github-actions[bot]", NOW - dt.timedelta(days=1))
        p = self.plan(comments=[rem, comment(ZIP_OLD)], labels=("needs-zip",))
        self.assertEqual(p.remove, ["needs-zip"])
        self.assertFalse(p.close)

    def test_reminder_written_once(self):
        rem = comment(triage.with_tag("needs-zip"), "github-actions[bot]", NOW - dt.timedelta(hours=2))
        self.assertTrue(self.plan(comments=[rem], labels=("needs-zip",)).empty())
        # label taken away by hand: no second reminder
        self.assertTrue(self.plan(comments=[rem]).empty())
        # label present without a comment: no second label work either
        self.assertTrue(self.plan(labels=("needs-zip",)).empty())

    def test_three_day_close_when_bot_is_last(self):
        rem = comment(triage.with_tag("needs-zip"), "github-actions[bot]", NOW - dt.timedelta(days=3))
        p = self.plan(comments=[rem], labels=("needs-zip",))
        self.assertTrue(p.close)
        self.assertEqual([t for t, _ in p.comments], ["closed-no-zip"])
        self.assertIn("reopened", p.comments[0][1])

    def test_not_yet_three_days(self):
        rem = comment(triage.with_tag("needs-zip"), "github-actions[bot]", NOW - dt.timedelta(days=2, hours=23))
        self.assertTrue(self.plan(comments=[rem], labels=("needs-zip",)).empty())

    def test_someone_wrote_after_the_bot(self):
        rem = comment(triage.with_tag("needs-zip"), "github-actions[bot]", NOW - dt.timedelta(days=4))
        for who in ("alice", "bob"):
            p = self.plan(comments=[rem, comment("any news?", who, NOW - dt.timedelta(days=1))], labels=("needs-zip",))
            self.assertTrue(p.empty(), who)

    def test_closes_only_once(self):
        rem = comment(triage.with_tag("needs-zip"), "github-actions[bot]", NOW - dt.timedelta(days=9))
        closed = comment(triage.with_tag("closed-no-zip"), "github-actions[bot]", NOW - dt.timedelta(days=5))
        self.assertTrue(self.plan(comments=[rem, closed], labels=("needs-zip",)).empty())

    def test_closed_issue_untouched(self):
        i = issue(self.BODY, state="closed", created=NOW - dt.timedelta(days=9))
        self.assertTrue(triage.plan_schedule(i, [], NOW).empty())


class CommentTagTests(unittest.TestCase):
    def test_every_text_carries_its_tag_and_is_plain(self):
        for name, text in triage.TEXTS.items():
            full = triage.with_tag(name, app="0.1", latest="0.2", other=1)
            self.assertIn(triage.tag_of(name), full)
            self.assertNotIn("!", text)
            self.assertTrue(all(ord(ch) < 128 for ch in text))

    def test_detection(self):
        c = comment("hello\n\n" + triage.tag_of("needs-zip"))
        self.assertTrue(triage.is_bot_comment(c, "needs-zip"))
        self.assertTrue(triage.is_bot_comment(c))
        self.assertFalse(triage.is_bot_comment(c, "duplicate"))
        self.assertFalse(triage.is_bot_comment(comment("hello")))

    def test_label_table_covers_the_labels(self):
        for name in ("report:crash", "sys:ios27", "mode:rooted", "old-version", "duplicate?", "needs-info", "needs-zip"):
            self.assertIn(name, triage.LABELS)
        self.assertIn("0.1.9.3", triage.label_spec("app:0.1.9.3")[1])


GEN_HEAD = "**What were you doing, and what went wrong?** (one short sentence helps most)\n\n\n"


def gen(happened, cause="x", app="0.1.9.3 (14)", extra=""):
    return "%s**What happened:** %s\n\n**Cause:**\n```\n%s\n```\n\n| | |\n|---|---|\n| App | %s |\n%s" % (
        GEN_HEAD, happened, cause, app, extra)


def labels_of(title, body):
    return [l for l, _ in backfill.classify(title, body)]


class BackfillTests(unittest.TestCase):
    def test_works(self):
        body = ("This comes from the app's \"works\" report: a guest ran on this phone.\n\nApp: 0.1.9.3 (14)\n"
                "Guest: iOS 27 (xnuhost), 6144 MiB RAM, screen Fast\nMode: without root\n")
        self.assertEqual(labels_of("Works: Samsung SM-X (SM8850): iOS 27", body),
                         ["report:works", "sys:ios27", "mode:rootless", "app:0.1.9.3"])

    def test_works_rooted_ios16(self):
        body = "This comes from the app's \"works\" report: x\n\nApp: 0.1.5 (7)\nGuest: iOS 16, 2048 MiB RAM\nMode: rooted\n"
        self.assertEqual(labels_of("Works: Moto: iOS 16", body), ["report:works", "sys:ios16", "mode:rooted", "app:0.1.5"])

    def test_rooted_report(self):
        body = "This comes from the app's \"how did it go\" report of the rooted mode: x\n\n| Part | How |\n- App: 0.1.9.3 (14)\n"
        self.assertEqual(labels_of("Rooted mode report: 24031PN0DC", body)[:2], ["rooted-report", "mode:rooted"])

    def test_port_request(self):
        body = "SM-S916U1 (dm2q), QTI SM8550, Android 17 (SDK 37). Floors: pass.\n\n```\nasoft-port-1:abc\n```\n"
        self.assertEqual(labels_of("Rooted mode port request: SM-S916U1", body), ["port-request", "mode:rooted"])
        self.assertEqual(labels_of("Rooted mode port update: X", "text\nasoft-port-1:abc"), ["port-request", "mode:rooted"])

    def test_port_title_without_generated_text_gets_nothing(self):
        self.assertEqual(labels_of("Rooted mode port request: X", "please add my phone"), [])

    def test_crash_xnuhost(self):
        body = gen("iOS 27 crashed after 6 min 36 s; xnuhost ended with signal 11 (SIGSEGV)")
        self.assertEqual(labels_of("iOS 27: xnuhost was ended by signal 11", body), ["report:crash", "sys:ios27", "app:0.1.9.3"])

    def test_crash_kernel_panic(self):
        body = gen("iOS 27 crashed after 9 min; xnuhost ended with exit code 4", app="0.1.9.2 (13)")
        self.assertEqual(labels_of("iOS 27: the iOS 27 kernel panicked (exit 4): panic(cpu 2)", body)[0], "report:crash")

    def test_crash_watchos_qemu(self):
        body = gen("watchOS crashed after 3 min 21 s; QEMU ended with signal 6 (SIGABRT)", app="0.1.9 (11)")
        self.assertEqual(labels_of("watchOS: newTextureWithDescriptor:: unsupported Format", body),
                         ["report:crash", "sys:watchos", "app:0.1.9"])

    def test_closed_by_android_during_guest(self):
        body = gen("The app was closed by Android while iOS 27 was running: low memory")
        self.assertEqual(labels_of("The app was closed by Android while iOS 27 was running: low memory", body)[:2],
                         ["report:crash", "sys:ios27"])

    def test_closed_by_android_during_setup(self):
        title = "The app was closed by Android while the iOS 26 and watchOS setup was running (Ramdisk)"
        got = labels_of(title, gen("x"))
        self.assertEqual(got[:3], ["report:setup", "sys:ios26", "sys:watchos"])

    def test_setup_stop(self):
        body = gen("iOS 27 setup stopped at its start", cause="This phone's CPU has no pointer authentication")
        self.assertEqual(labels_of("iOS 27 setup: This phone's CPU has no pointer authentication", body),
                         ["report:setup", "sys:ios27", "app:0.1.9.3"])

    def test_setup_shared_part_and_plain_setup(self):
        self.assertEqual(labels_of("iOS 26 / watchOS (shared part) setup: Not enough room", gen("x"))[:3],
                         ["report:setup", "sys:ios26", "sys:watchos"])
        self.assertEqual(labels_of("Setup stopped: java.io.IOException: Not enough room", gen("App log, from Logs"))[0],
                         "report:setup")
        self.assertEqual(labels_of("Import setup: the file ends early", gen("x"))[0], "report:setup")

    def test_app_log_kinds(self):
        self.assertEqual(labels_of("App log", gen("The app's log, from Logs"))[0], "report:app")
        self.assertEqual(labels_of("Native-el0: enters 4", gen("QEMU stderr, from Logs"))[0], "report:app")
        self.assertEqual(labels_of("Setup record 2026-1-setup (0 failed helper runs)", gen("App log, from Logs"))[0], "report:app")
        self.assertEqual(labels_of("Helper run: held (paused)", gen("App log, from Logs"))[0], "report:app")

    def test_app_crash_title(self):
        self.assertEqual(labels_of("The app crashed: UnsatisfiedLinkError", gen("The app crashed: x"))[0], "report:crash")

    def test_gpu_check(self):
        body = GEN_HEAD.replace("went wrong?", "went wrong?") + "**What happened:** x\n\n| App | 0.1.5 (7) |\n"
        self.assertEqual(labels_of("GPU check: This phone's GPU is not supported yet.", body), ["gpu-check", "app:0.1.5"])
        self.assertEqual(labels_of("x", "ASoftware iOS GPU check\n\nGPU: ...")[:1], ["gpu-check"])

    def test_mode_line_in_generated_body(self):
        body = gen("iOS 27 setup stopped", extra="Mode: rooted\n")
        self.assertIn("mode:rooted", labels_of("iOS 27 setup: x", body))

    def test_redacted_version_gives_no_app_label(self):
        body = gen("iOS 27 crashed after 1 min; xnuhost ended with signal 11", app="<ip> (12)")
        self.assertEqual(labels_of("iOS 27: x", body), ["report:crash", "sys:ios27"])

    def test_hand_written_title_names_one_system(self):
        self.assertEqual(labels_of("Hang permanently iOS 16", "it hangs"), ["sys:ios16"])
        self.assertEqual(labels_of("Quiero ios 27", "hola"), ["sys:ios27"])
        self.assertEqual(labels_of("Watchos is way lighter than iOS 27", "x"), [])
        self.assertEqual(labels_of("More optimizations for iOS 26/27", "x"), ["sys:ios26"])
        self.assertEqual(labels_of("Performance issues on the S22", "slow"), [])
        self.assertEqual(labels_of("ios 160 beta", "x"), [])

    def test_hand_written_gets_no_kind_mode_or_app(self):
        got = labels_of("iOS 27 with root boots", "Mode: rooted\nApp: 0.1.9.3 (14)\nit boots")
        self.assertEqual(got, ["sys:ios27"])

    def test_generated_template_with_hand_title_and_no_kind(self):
        self.assertEqual(labels_of("??", gen("something else entirely")), [])

    def test_marker_issues_are_skipped(self):
        self.assertEqual(backfill.plan_issue(issue("iOS 27 setup\n" + marker(), labels=())), [])

    def test_existing_labels_are_not_added_again(self):
        i = {"number": 1, "title": "iOS 27 setup: x", "body": gen("iOS 27 setup stopped"), "labels": [{"name": "sys:ios27"}]}
        self.assertEqual([l for l, _ in backfill.plan_issue(i)], ["report:setup", "app:0.1.9.3"])
        i["labels"] = [{"name": "report:crash"}, {"name": "app:0.1.9.2"}]
        self.assertEqual([l for l, _ in backfill.plan_issue(i)], ["sys:ios27"])

    def test_never_comments_or_closes(self):
        with open(os.path.join(os.path.dirname(os.path.abspath(__file__)), "backfill.py"), encoding="utf-8") as f:
            src = f.read()
        for word in ("comment(", "close_not_planned", "state=closed"):
            self.assertNotIn(word, src)

    def test_dry_run_table(self):
        import io
        out = io.StringIO()
        rows = [({"number": 7, "state": "OPEN", "title": "iOS 27 setup: x", "body": gen("x"), "labels": []},
                 [("report:setup", "setup-title")])]
        backfill.report(rows, out)
        self.assertIn("#7", out.getvalue())
        self.assertIn("report:setup", out.getvalue())


if __name__ == "__main__":
    unittest.main()
