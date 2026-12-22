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

    def test_a_request_with_answers_is_a_rooted_report_too(self):
        end = marker(kind="port", system="none", mode="rooted", sig="-")
        for body, wanted in (("asoft-port-status-1: boot=ok\n", True), ("only the facts\n", False)):
            plan = triage.plan_event(issue(body + end), [], "0.2.0", [])
            self.assertEqual("rooted-report" in plan.add, wanted)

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
        self.assertEqual(labels_of("Works: Moto: iOS 16", body), ["report:works", "sys:ios16", "mode:rooted", "app:0.1.5", "works:old"])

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

    def test_label_plan_gives_only_labels(self):
        # plan_issue answers (label, rule) pairs and the label branch of main() only calls add_labels
        i = {"number": 1, "title": "Works: X: iOS 27", "state": "OPEN", "labels": [],
             "body": "This comes from the app's \"works\" report: x\n\nApp: 0.1.9.3 (14)\n"}
        got = backfill.plan_issue(i)
        self.assertTrue(got and all(isinstance(l, str) and isinstance(r, str) for l, r in got))
        with open(os.path.join(os.path.dirname(os.path.abspath(__file__)), "backfill.py"), encoding="utf-8") as f:
            src = f.read()
        labels_branch = src.split("rows = [(i, plan_issue(i))")[1]
        for word in ("comment(", "gh.close", "close_not_planned"):
            self.assertNotIn(word, labels_branch)

    def test_dry_run_table(self):
        import io
        out = io.StringIO()
        rows = [({"number": 7, "state": "OPEN", "title": "iOS 27 setup: x", "body": gen("x"), "labels": []},
                 [("report:setup", "setup-title")])]
        backfill.report(rows, out)
        self.assertIn("#7", out.getvalue())
        self.assertIn("report:setup", out.getvalue())


# ------------------------------------------------ closing rules (works, device limits, stale needs-info)

WORKS_BODY = ("## Description\n\n---\n\nThis comes from the app's \"works\" report: a guest ran on this phone.\n\nApp: 0.1.9.3 (14)\n"
              "Guest: iOS 27, 6144 MiB RAM\n\nAnything that does not work: %s\n")


def titled(title, body, **kw):
    i = issue(body, **kw)
    i["title"] = title
    return i


def works_issue(text="", title="Works: Samsung SM-X (SM8850): iOS 27", **kw):
    return titled(title, (WORKS_BODY % text) + marker(kind="works", mode="rootless", sig="-") + "\n", **kw)


def refusal_issue(title, cause, kind="setup", **kw):
    body = "## Description\n\n---\n\n**What happened:** setup stopped\n\n**Cause:**\n```\n%s\n```\n\n" % cause
    return titled(title, body + marker(kind=kind, sig="-") + "\n", **kw)


NO_ROOM = "Not enough room: 4.5 GB free, about 12.9 GB needed. Free some space, then tap Resume."
NO_PAC = "This phone's CPU has no pointer authentication (Armv8.3 and newer cores have it); iOS 27 needs it."


def ev(i, comments=()):
    return triage.plan_event(i, list(comments), "0.1.9.3", [])


class WorksRuleTests(unittest.TestCase):
    def assertLabelsOnly(self, p, msg=None):
        self.assertIsNone(p.close, msg)
        self.assertEqual(p.comments, [], msg)

    def test_works_report_gets_labels_only(self):
        p = ev(works_issue(), [])
        self.assertLabelsOnly(p)
        self.assertEqual(p.add[:3], ["report:works", "sys:ios27", "mode:rootless"])
        self.assertIn("app:0.1.9.3", p.add)
        self.assertNotIn("needs-info", p.add)

    def test_works_report_stays_untouched_whatever_the_comments(self):
        bot = comment(triage.with_tag("old-version", app="0.1", latest="0.2"), author="bot")
        for comments in ([], [comment("thanks")], [bot], [comment("hello"), bot], [bot, comment("hello")]):
            self.assertLabelsOnly(ev(works_issue(), comments))

    def test_works_report_with_an_empty_description_is_not_needs_info(self):
        i = titled("Works: X: iOS 27", "## Description\n\n---\n\n" + (WORKS_BODY % "").split("---\n\n", 1)[1]
                   + marker(kind="works", sig="-") + "\n", labels=["report:works"])
        self.assertNotIn("needs-info", ev(i).add)
        self.assertLabelsOnly(ev(i))

    def test_stale_works_report_is_never_closed(self):
        old = NOW - dt.timedelta(days=90)
        i = works_issue(created=old, labels=["report:works", "sys:ios27", "mode:rootless", "app:0.1.9.3"])
        self.assertTrue(ev(i).empty())
        self.assertTrue(triage.plan_stale_info(i, [], NOW).empty())
        # even with the label and the question a stale needs-info close would need
        j = works_issue(created=old, labels=["needs-info"])
        ask = comment(triage.with_tag("needs-info"), author="bot", at=old)
        self.assertTrue(triage.plan_stale_info(j, [ask], NOW).empty())
        self.assertTrue(triage.plan_schedule(j, [ask], NOW).empty())

    def test_no_works_text_or_tag_remains(self):
        self.assertNotIn("closed-works", triage.TEXTS)
        self.assertNotIn("closed-works", triage.CLOSE_TAGS)

    def test_partial_title_keeps_it_open_and_labels_it(self):
        for t in ("Partially Works: Samsung SM-S948B: iOS 26 /W Lot of Issues", "not working Nothing A065: iOS 16",
                  "Works: X: iOS 27 does not work", "Works: X (it doesn't work)", "PARTLY works: X"):
            p = ev(works_issue(title=t))
            self.assertLabelsOnly(p, t)
            self.assertIn("works:partial", p.add, t)

    def test_partial_in_the_persons_text(self):
        for t in ("It partially works, apps crash", "stuck on the apple logo for 30 min", "it does not work at all",
                  "never booted"):
            p = ev(works_issue(text=t))
            self.assertLabelsOnly(p, t)
            self.assertIn("works:partial", p.add, t)

    def test_list_of_broken_parts_is_not_partial(self):
        for t in ("Camera, sound, wifi", "slow but fine", "the camera does not work", "Wifi is not working"):
            p = ev(works_issue(text=t))
            self.assertLabelsOnly(p, t)
            self.assertNotIn("works:partial", p.add, t)

    def test_the_apps_own_closing_line_is_not_a_partial_statement(self):
        self.assertNotIn("works:partial", ev(works_issue()).add)

    def test_description_section_counts_as_the_persons_text(self):
        body = "## Description\n> it only partially works\n\n---\n\n" + (WORKS_BODY % "").split("---\n\n", 1)[1]
        p = ev(titled("Works: X: iOS 27", body + marker(kind="works", sig="-") + "\n"))
        self.assertIn("works:partial", p.add)
        self.assertIsNone(p.close)

    def test_not_closed_when_duplicate(self):
        sig = lambda i: dict(i, body=i["body"].replace("sig=-", "sig=0123456789ab"))
        a = sig(refusal_issue("iOS 16 setup: " + NO_ROOM, NO_ROOM))
        other = dict(a, number=3)
        p = triage.plan_event(a, [], "0.1.9.3", [other])
        self.assertIn("duplicate?", p.add)
        self.assertIsNone(p.close)
        self.assertNotIn("closed-no-room", [n for n, _ in p.comments])

    def test_not_closed_when_already_closed_or_closed_once_before(self):
        self.assertIsNone(ev(refusal_issue("iOS 16 setup: " + NO_ROOM, NO_ROOM, state="closed")).close)
        again = comment(triage.with_tag("closed-no-info"), author="bot")
        self.assertIsNone(ev(refusal_issue("iOS 16 setup: " + NO_ROOM, NO_ROOM), [again]).close)

    def test_pull_request_and_no_marker_are_left_alone(self):
        i = works_issue()
        i["pull_request"] = {}
        self.assertTrue(ev(i).empty())
        # a works report without a marker (an app of 0.1.x) gets its labels, and nothing but labels
        p = ev(titled("Works: x", "This comes from the app's \"works\" report: x"))
        self.assertEqual((p.add, p.comments, p.close, p.remove), (["report:works"], [], None, []))

    def test_other_kinds_are_not_closed(self):
        for k in ("crash", "describe", "port", "rooted"):
            i = titled("Works: x", BODY_OK + marker(kind=k, sig="-"))
            self.assertIsNone(ev(i).close, k)


class DeviceRuleTests(unittest.TestCase):
    def test_no_room_gets_label_comment_and_close_not_planned(self):
        p = ev(refusal_issue("iOS 16 setup: " + NO_ROOM, NO_ROOM))
        self.assertIn("device:no-room", p.add)
        self.assertEqual(p.close, "not_planned")
        self.assertEqual([n for n, _ in p.comments], ["closed-no-room"])
        self.assertIn("free", p.comments[0][1])
        self.assertNotIn("!", p.comments[0][1].split("<!--")[0])

    def test_no_room_variants(self):
        for t in ("Setup stopped: java.io.IOException: " + NO_ROOM, "iOS 26 / watchOS (shared part) setup: " + NO_ROOM):
            self.assertEqual(ev(refusal_issue(t, NO_ROOM, kind="app")).close, "not_planned", t)

    def test_no_room_needs_the_words_in_title_and_body(self):
        self.assertIsNone(ev(refusal_issue("iOS 16 setup: stopped", NO_ROOM)).close)
        self.assertIsNone(ev(refusal_issue("iOS 16 setup: " + NO_ROOM, "something else")).close)

    def test_no_room_not_closed_after_a_person_wrote_or_when_closed_before(self):
        i = refusal_issue("iOS 16 setup: " + NO_ROOM, NO_ROOM)
        self.assertIsNone(ev(i, [comment("I freed it")]).close)
        self.assertIsNone(ev(i, [comment(triage.with_tag("closed-no-room"), author="bot")]).close)
        self.assertTrue(ev(i, [comment(triage.with_tag("closed-no-room"), author="bot")]).comments == [])

    def test_no_room_crash_kind_is_not_closed(self):
        self.assertIsNone(ev(refusal_issue("iOS 16 setup: " + NO_ROOM, NO_ROOM, kind="crash")).close)

    def test_no_pac_only_a_label(self):
        p = ev(refusal_issue("iOS 27 setup: " + NO_PAC, NO_PAC))
        self.assertIn("device:no-pac", p.add)
        self.assertIsNone(p.close)
        self.assertNotIn("closed-no-room", [n for n, _ in p.comments])
        self.assertEqual([n for n, _ in p.comments if n in triage.CLOSE_TAGS], [])

    def test_gpu_only_a_label(self):
        for t in ("GPU check: This phone's GPU (Mali-G78 MC14) is not supported yet.",
                  "GPU check: iOS 26 and watchOS will not run on this phone (Mali-G57)"):
            p = ev(refusal_issue(t, "the GPU lacks sparseBinding", kind="describe"))
            self.assertIn("device:gpu", p.add, t)
            self.assertIsNone(p.close, t)
            self.assertEqual(p.comments, [], t)

    def test_gpu_check_that_passed_is_no_limit(self):
        p = ev(refusal_issue("GPU check: Your GPU (Turnip Adreno (TM) 640) can run iOS 26 and watchOS.",
                             "the GPU has sparseBinding", kind="describe"))
        self.assertNotIn("device:gpu", p.add)

    def test_gpu_needs_a_generated_title(self):
        self.assertNotIn("device:gpu", ev(refusal_issue("my GPU is bad", "GPU lacks x")).add)

    def test_label_exists_already(self):
        i = refusal_issue("iOS 27 setup: " + NO_PAC, NO_PAC, labels=["device:no-pac"])
        self.assertNotIn("device:no-pac", ev(i).add)

    def test_helper_labels(self):
        for n in ("device:no-room", "device:no-pac", "device:gpu", "works:partial"):
            self.assertIn(n, triage.LABELS)
            self.assertTrue(triage.is_helper_label(n))
        self.assertTrue(triage.is_helper_label("app:0.1.9"))
        self.assertFalse(triage.is_helper_label("bug"))


def stale_issue(**kw):
    kw.setdefault("labels", ["needs-info", "report:describe"])
    kw.setdefault("created", NOW - dt.timedelta(days=20))
    return titled("It broke", BODY_EMPTY + marker(kind="describe") + "\n", **kw)


ASK_AT = NOW - dt.timedelta(days=15)
ASK = comment(triage.with_tag("needs-info"), author="bot", at=ASK_AT)


class StaleInfoTests(unittest.TestCase):
    def plan(self, i=None, comments=(ASK,), now=NOW, **kw):
        return triage.plan_stale_info(i or stale_issue(), list(comments), now, **kw)

    def test_closes_after_14_days(self):
        p = self.plan()
        self.assertEqual(p.close, "not_planned")
        self.assertEqual([n for n, _ in p.comments], ["closed-no-info"])
        self.assertNotIn("!", p.comments[0][1].split("<!--")[0])

    def test_exactly_14_days_and_just_under(self):
        self.assertEqual(self.plan(now=ASK_AT + dt.timedelta(days=14)).close, "not_planned")
        self.assertIsNone(self.plan(now=ASK_AT + dt.timedelta(days=14) - dt.timedelta(seconds=1)).close)

    def test_a_comment_after_the_helper_cancels_it(self):
        self.assertTrue(self.plan(comments=[ASK, comment("here is more", at=NOW - dt.timedelta(days=3))]).empty())

    def test_the_last_comment_must_be_the_helpers(self):
        later = comment(triage.with_tag("old-version", app="0.1", latest="0.2"), author="bot", at=NOW - dt.timedelta(days=1))
        self.assertEqual(self.plan(comments=[ASK, later]).close, "not_planned")

    def test_needs_the_label_and_the_helpers_comment(self):
        self.assertTrue(self.plan(stale_issue(labels=["report:describe"])).empty())
        self.assertTrue(self.plan(comments=[]).empty())
        self.assertTrue(self.plan(comments=[comment("hello", author="bot", at=ASK_AT)]).empty())

    def test_a_description_that_came_ends_it(self):
        i = titled("x", "## Description\n> it closes by itself\n\n" + marker(kind="describe") + "\n", labels=["needs-info"])
        self.assertTrue(self.plan(i).empty())
        i = titled("x", BODY_EMPTY.replace("```\n```", "```\npanic\n```") + marker(kind="describe") + "\n", labels=["needs-info"])
        self.assertTrue(self.plan(i).empty())

    def test_never_crash_duplicate_old_version_or_other_kinds(self):
        crash = titled("x", BODY_EMPTY + marker(kind="crash") + "\n", labels=["needs-info"])
        self.assertTrue(self.plan(crash).empty())
        for l in ("duplicate?", "old-version"):
            self.assertTrue(self.plan(stale_issue(labels=["needs-info", l])).empty(), l)
        self.assertTrue(self.plan(titled("x", BODY_EMPTY + marker(kind="works") + "\n", labels=["needs-info"])).empty())

    def test_never_hand_written_pr_closed_or_reopened(self):
        self.assertTrue(self.plan(titled("x", "## Description\n\n", labels=["needs-info"])).empty())
        pr = stale_issue()
        pr["pull_request"] = {}
        self.assertTrue(self.plan(pr).empty())
        self.assertTrue(self.plan(stale_issue(state="closed")).empty())
        self.assertTrue(self.plan(reopened=True).empty())

    def test_at_most_one_close_ever(self):
        for tag in triage.CLOSE_TAGS:
            gone = comment(triage.with_tag(tag), author="bot", at=NOW - dt.timedelta(days=1))
            self.assertTrue(self.plan(comments=[ASK, gone]).empty(), tag)

    def test_zip_close_uses_the_same_guard(self):
        body = BODY_OK + marker(zip_req=True)
        i = issue(body, labels=["needs-zip"], created=NOW - dt.timedelta(days=10))
        rem = comment(triage.with_tag("needs-zip"), author="bot", at=NOW - dt.timedelta(days=4))
        self.assertEqual(triage.plan_schedule(i, [rem], NOW).close, "not_planned")
        done = comment(triage.with_tag("closed-no-room"), author="bot", at=NOW - dt.timedelta(days=3))
        self.assertIsNone(triage.plan_schedule(i, [rem, done], NOW).close)

    def test_drop_close_removes_the_comment_too(self):
        p = self.plan()
        triage.drop_close(p)
        self.assertTrue(p.empty())

    def test_describe_says_the_reason(self):
        self.assertIn("close as not planned", ev(refusal_issue("iOS 16 setup: " + NO_ROOM, NO_ROOM)).describe())
        self.assertIn("close as not planned", self.plan().describe())


def old_issue(title, body, number=5, author="alice", state="OPEN", labels=(), comments=()):
    return {"number": number, "title": title, "body": body, "state": state, "author": {"login": author},
            "labels": [{"name": l} for l in labels], "comments": [{"author": {"login": a}} for a in comments]}


OLD_WORKS = "This comes from the app's \"works\" report: x\n\nApp: 0.1.7 (9)\nGuest: iOS 26, 6144 MiB RAM\n\nAnything that does not work: %s"


class OldWorksTests(unittest.TestCase):
    def test_a_qemu_time_system_from_an_older_app_is_old(self):
        for s in ("ios26", "ios16", "watchos"):
            for app in ("0.1.9.3", "0.1.5", "0.1.9.2-dev"):
                self.assertTrue(triage.works_old(s, app), (s, app))
            for app in ("0.2.0", "0.2.1", "1.0", "", "unknown"):
                self.assertFalse(triage.works_old(s, app), (s, app))
        for app in ("0.1.9.3", "0.2.0"):
            self.assertFalse(triage.works_old("ios27", app))
            self.assertFalse(triage.works_old("macos", app))
            self.assertFalse(triage.works_old("none", app))

    def test_a_marked_works_report_gets_the_label_only(self):
        body = (WORKS_BODY % "") + marker(kind="works", system="ios16", app="0.1.9.3", sig="-") + "\n"
        p = triage.plan_event(titled("Works: Foo Bar (SM1): iOS 16", body), [], "0.1.9.3", [])
        self.assertIn("works:old", p.add)
        self.assertIsNone(p.close)
        body = (WORKS_BODY % "") + marker(kind="works", system="ios16", app="0.2.0", sig="-") + "\n"
        self.assertNotIn("works:old", triage.plan_event(titled("Works: Foo Bar (SM1): iOS 16", body), [], "0.2.0", []).add)
        body = (WORKS_BODY % "") + marker(kind="works", system="ios27", app="0.1.9.3", sig="-") + "\n"
        self.assertNotIn("works:old", triage.plan_event(titled("Works: Foo Bar (SM1): iOS 27", body), [], "0.1.9.3", []).add)

    def test_a_works_report_without_a_marker_is_labelled_by_the_event(self):
        p = triage.plan_event(old_issue("Works: X (SM1, Adreno 1): iOS 26", OLD_WORKS % ""), [], "0.2.0", [])
        self.assertEqual(sorted(p.add), ["app:0.1.7", "report:works", "sys:ios26", "works:old"])
        self.assertEqual((p.comments, p.close, p.remove), ([], None, []))
        # iOS 27 from an older app: the usual labels, not works:old
        b27 = OLD_WORKS.replace("Guest: iOS 26, 6144 MiB RAM", "Guest: iOS 27 (xnuhost)") % ""
        p = triage.plan_event(old_issue("Works: X (SM1, Adreno 1): iOS 27", b27), [], "0.2.0", [])
        self.assertEqual(sorted(p.add), ["app:0.1.7", "report:works", "sys:ios27"])
        # labels it already has are not added again
        p = triage.plan_event(old_issue("Works: X: iOS 26", OLD_WORKS % "", labels=["report:works", "works:old"]), [], "0.2.0", [])
        self.assertEqual(sorted(p.add), ["app:0.1.7", "sys:ios26"])

    def test_nothing_else_without_a_marker_is_touched_by_the_event(self):
        for t, b in (("iOS 16 is slow", "help"), ("GPU check: x", "ASoftware iOS GPU check\nApp: 0.1.7 (9)"),
                     ("Works: X: iOS 16", "it works")):
            self.assertTrue(triage.plan_event(old_issue(t, b), [], "0.2.0", []).empty(), t)

    def test_the_backfill_gives_the_same_label(self):
        got = [l for l, _ in backfill.classify("Works: X: iOS 26", OLD_WORKS % "")]
        self.assertIn("works:old", got)
        b27 = OLD_WORKS.replace("Guest: iOS 26, 6144 MiB RAM", "Guest: iOS 27 (xnuhost)") % ""
        self.assertNotIn("works:old", [l for l, _ in backfill.classify("Works: X: iOS 27", b27)])


class BackfillCloseTests(unittest.TestCase):
    def test_works_open_is_never_closed_or_commented(self):
        for kw in ({}, {"comments": ["alice"]}, {"state": "CLOSED"}, {"labels": ["report:works", "app:0.1.7"]}):
            self.assertIsNone(backfill.plan_close(old_issue("Works: X: iOS 26", OLD_WORKS % "", **kw)), kw)

    def test_no_plan_ever_closes_completed_or_comments_on_works(self):
        for t, b in (("Works: X: iOS 26", OLD_WORKS % ""), ("Partially Works: X", OLD_WORKS % "")):
            p = backfill.plan_close(old_issue(t, b))
            self.assertTrue(p is None or (p[3], p[4]) == (None, None))

    def test_works_closed_already_is_left_alone(self):
        self.assertIsNone(backfill.plan_close(old_issue("Works: X", OLD_WORKS % "", state="CLOSED")))

    def test_works_partial_is_label_only_even_closed(self):
        p = backfill.plan_close(old_issue("Partially Works: X: iOS 26", OLD_WORKS % "", state="CLOSED"))
        self.assertEqual((p[0], p[2], p[3], p[4]), (backfill.LABEL_ONLY, ["works:partial"], None, None))
        self.assertIsNone(backfill.plan_close(old_issue("Partially Works: X", OLD_WORKS % "", labels=["works:partial"])))

    def test_the_label_plan_adds_the_new_labels_too(self):
        got = [l for l, _ in backfill.plan_issue(old_issue("Partially Works: X: iOS 26", OLD_WORKS % ""))]
        self.assertIn("works:partial", got)
        got = [l for l, _ in backfill.plan_issue(old_issue("iOS 16 setup: " + NO_ROOM, gen("x", cause=NO_ROOM)))]
        self.assertIn("device:no-room", got)

    def test_eligibility(self):
        t, b = "iOS 16 setup: " + NO_ROOM, gen("x", cause=NO_ROOM)
        ok = lambda **kw: backfill.plan_close(old_issue(t, b, **kw))[0] == backfill.CLOSE_NOT_PLANNED
        self.assertTrue(ok())
        self.assertTrue(ok(comments=["alice"]))
        self.assertTrue(ok(labels=["report:setup", "app:0.1.9.3", "sys:ios16"]))
        self.assertFalse(ok(comments=["alice", "maintainer"]))
        self.assertFalse(ok(comments=["github-actions[bot]"]))
        self.assertFalse(ok(labels=["report:setup", "bug"]))
        self.assertFalse(ok(labels=["duplicate?"]))
        self.assertFalse(ok(state="CLOSED"))

    def test_no_room_open_is_closed_not_planned(self):
        p = backfill.plan_close(old_issue("iOS 16 setup: " + NO_ROOM, gen("iOS 16 setup stopped", cause=NO_ROOM)))
        self.assertEqual(p[0], backfill.CLOSE_NOT_PLANNED)
        self.assertEqual((p[1], p[2], p[3], p[4]), ("device-no-room", ["device:no-room"], "closed-no-room", "not_planned"))

    def test_no_room_closed_or_with_a_person_is_label_only(self):
        t, b = "iOS 16 setup: " + NO_ROOM, gen("x", cause=NO_ROOM)
        self.assertEqual(backfill.plan_close(old_issue(t, b, state="CLOSED"))[0], backfill.LABEL_ONLY)
        self.assertEqual(backfill.plan_close(old_issue(t, b, comments=["bob"]))[0], backfill.LABEL_ONLY)
        self.assertIsNone(backfill.plan_close(old_issue(t, b, state="CLOSED", labels=["device:no-room"])))

    def test_no_pac_and_gpu_label_only_even_when_open(self):
        p = backfill.plan_close(old_issue("iOS 27 setup: " + NO_PAC, gen("x", cause=NO_PAC)))
        self.assertEqual((p[0], p[1], p[2], p[3]), (backfill.LABEL_ONLY, "device-no-pac", ["device:no-pac"], None))
        p = backfill.plan_close(old_issue("GPU check: This phone's GPU (Mali-G57) is not supported yet.", gen("x", cause="GPU")))
        self.assertEqual((p[0], p[2], p[4]), (backfill.LABEL_ONLY, ["device:gpu"], None))
        p = backfill.plan_close(old_issue("Exynos 2400", "ASoftware iOS GPU check\n\nGPU: x"))
        self.assertEqual(p[2], ["device:gpu"])

    def test_hand_written_and_marker_issues_get_nothing(self):
        self.assertIsNone(backfill.plan_close(old_issue("Not enough room on my phone", "I have no space")))
        self.assertIsNone(backfill.plan_close(old_issue("iOS 16 setup: " + NO_ROOM, gen("x", cause=NO_ROOM) + marker(kind="setup", sig="-"))))
        self.assertIsNone(backfill.plan_close(old_issue("Works: x", "hand written works " + marker(kind="works"))))

    def test_crash_and_other_generated_reports_get_nothing(self):
        self.assertIsNone(backfill.plan_close(old_issue("iOS 27: xnuhost was ended by signal 11", gen("iOS 27 crashed after 6 min; xnuhost ended with signal 11"))))

    def test_report_table(self):
        import io
        out = io.StringIO()
        i = old_issue("iOS 16 setup: " + NO_ROOM, gen("x", cause=NO_ROOM))
        backfill.report_close([(i, backfill.plan_close(i))], out)
        self.assertIn("comment+close not planned", out.getvalue())
        self.assertIn("device-no-room", out.getvalue())
        self.assertIn("#5", out.getvalue())

    def test_plan_argument(self):
        import contextlib
        import io
        with contextlib.redirect_stderr(io.StringIO()), self.assertRaises(SystemExit):
            backfill.main(["--repo", "a/b", "--plan", "bogus"])

    def test_all_comment_texts_are_plain(self):
        for name in ("closed-no-room", "closed-no-info", "closed-no-zip"):
            t = triage.TEXTS[name]
            self.assertTrue(t.startswith("This is the project's helper"), name)
            self.assertNotIn("!", t)
            self.assertTrue(all(ord(c) < 128 for c in t), name)
            self.assertLess(len(t), 520, name)


if __name__ == "__main__":
    unittest.main()
