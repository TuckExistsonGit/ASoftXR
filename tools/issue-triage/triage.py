#!/usr/bin/env python3
"""Issue triage for the issues the app opens (the "asoft-report" marker on their last line).

The logic is plain functions on plain data (parse_marker, plan_event, plan_schedule, ...), so the tests need no network.
The only code that talks to GitHub is class Gh, which calls the `gh` CLI (GH_TOKEN from the environment).

  python3 -I tools/issue-triage/triage.py event --repo OWNER/REPO --issue 123 [--dry-run]
  python3 -I tools/issue-triage/triage.py schedule --repo OWNER/REPO [--dry-run]

Nothing here closes an issue except the one rule of plan_schedule (a requested log zip that never came, three days after
the reminder, nobody having written since). Everything else is labels and one comment per kind, written once.
"""
import argparse
import datetime as dt
import json
import os
import re
import subprocess
import sys
import time
import urllib.parse

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))

TAG_PREFIX = "asoft-triage:"
ZIP_WAIT = dt.timedelta(minutes=10)
CLOSE_WAIT = dt.timedelta(days=3)

KINDS = ("crash", "setup", "app", "describe", "works", "port", "port-status", "rooted")
# the kinds whose body is not a free description of a problem: the needs-info rule does not apply to them
NO_NEEDS_INFO = ("works", "port", "port-status", "rooted")
SYSTEMS = ("ios27", "macos", "ios16", "watchos")
MODES = ("rooted", "rootless")

# name -> (colour, description); app:<version> labels are made from APP_LABEL
LABELS = {
    "report:crash": ("d73a4a", "The guest or the app ended"),
    "report:setup": ("fbca04", "A setup stopped or stalled"),
    "report:app": ("c5def5", "The app's own log or a test log"),
    "report:describe": ("bfd4f2", "The person described a problem"),
    "report:works": ("0e8a16", "A guest ran on this phone"),
    "report:port": ("006b75", "A port request from the app"),
    "report:port-status": ("006b75", "A port status report from the app"),
    "report:rooted": ("006b75", "A rooted-mode report from the app"),
    "sys:ios27": ("5319e7", "iOS 27"),
    "sys:ios26": ("5319e7", "iOS 26 (older versions of the app)"),
    "sys:ios16": ("5319e7", "iOS 16"),
    "sys:watchos": ("5319e7", "watchOS"),
    "sys:macos": ("5319e7", "macOS"),
    "mode:rooted": ("1d76db", "Rooted mode"),
    "mode:rootless": ("1d76db", "Rootless mode"),
    "old-version": ("e4e669", "Reported on an app version older than the newest release"),
    "duplicate?": ("cfd3d7", "Another open issue has the same signature"),
    "needs-info": ("d876e3", "The report says nothing about what happened"),
    "needs-zip": ("f9d0c4", "The log zip the app asked for is missing"),
    "port-request": ("006b75", "A request for a rooted-mode port"),
    "rooted-report": ("006b75", "A rooted-mode test report"),
    "gpu-check": ("c2e0c6", "A GPU check report"),
}
APP_LABEL = ("ededed", "Reported on this app version")


def label_spec(name):
    if name in LABELS:
        return LABELS[name]
    if name.startswith("app:"):
        return (APP_LABEL[0], "Reported on app version " + name[4:])
    return ("ededed", "")


# ---------------------------------------------------------------- the marker

MARKER_RE = re.compile(r"<!--\s*asoft-report\s+v1\b(.*?)-->", re.S)
# the marker is a whole line of its own, not quoted, and the last non-empty line of the body
MARKER_LINE_RE = re.compile(r"^\s*<!--\s*asoft-report\s+v1\b(.*?)-->\s*$")
SIG_RE = re.compile(r"^(?:[0-9a-f]{12}|-)$")
# what ReportMarker.word() writes: letters, digits and . _ + -, and "unknown" when the app did not know its version
APP_RE = re.compile(r"^[A-Za-z0-9._+-]+$")


def split_marker(body):
    """(body without its marker line, the regex match of the marker line or None). Only the last non-empty line of the body
    can be the marker, and only unquoted: a marker inside the person's description (a quote, or anywhere else) is text."""
    lines = (body or "").splitlines()
    for i in range(len(lines) - 1, -1, -1):
        if not lines[i].strip():
            continue
        m = MARKER_LINE_RE.match(lines[i])
        if m:
            return "\n".join(lines[:i]), m
        break
    return "\n".join(lines), None


def parse_marker(body):
    """The marker of the body (its last non-empty line, unquoted), or None.

    Returns {"kind", "system", "mode", "app", "sig", "zip_req"}. Unknown keys and tokens are ignored; a marker with an
    unknown kind, system or mode value, or a sig that is not 12 lowercase hex digits or "-", is malformed (None).
    A missing key defaults to "none" (system, mode), "" (app) or "-" (sig); kind is required."""
    m = split_marker(body)[1]
    if m is None:
        return None
    fields = {}
    zip_req = False
    for tok in m.group(1).split():
        if tok == "zip-req":
            zip_req = True
        elif "=" in tok:
            k, v = tok.split("=", 1)
            fields.setdefault(k, v)
    kind = fields.get("kind")
    system = fields.get("system", "none")
    mode = fields.get("mode", "none")
    app = fields.get("app", "")
    sig = fields.get("sig", "-")
    if kind not in KINDS or system not in SYSTEMS + ("none",) or mode not in MODES + ("none",):
        return None
    if not SIG_RE.match(sig) or (app and not APP_RE.match(app)):
        return None
    if app == "unknown":
        app = ""
    return {"kind": kind, "system": system, "mode": mode, "app": app, "sig": sig, "zip_req": zip_req}


# ------------------------------------------------------------------ versions

TAG_RE = re.compile(r"^v?(\d+(?:\.\d+)*)$")


def version_tuple(text):
    """(0, 1, 9, 3) from "0.1.9.3", "v0.1.9.3" or "0.1.9.3-sysmem976" (the suffix is dropped); None if there is no number."""
    m = re.match(r"^v?(\d+(?:\.\d+)*)", (text or "").strip())
    if not m:
        return None
    return tuple(int(x) for x in m.group(1).split("."))


def compare_versions(a, b):
    """-1, 0 or 1; missing trailing parts count as 0 (0.1.9 == 0.1.9.0). None when one side has no number."""
    ta, tb = version_tuple(a), version_tuple(b)
    if ta is None or tb is None:
        return None
    n = max(len(ta), len(tb))
    ta += (0,) * (n - len(ta))
    tb += (0,) * (n - len(tb))
    return (ta > tb) - (ta < tb)


def latest_release_version(releases):
    """The newest published app version from the releases list (REST objects).

    Only published (not draft, not pre-release) releases whose tag is a plain version ("v0.1.9.3") count. The repository
    also holds releases of data kits ("hosted27-kit-..."), test builds ("test-976-sysmem", "v0.1.6-mali1") and, where the
    Windows launcher is published, tags of another naming: none of those match, so none is taken for the app."""
    best = None
    for r in releases:
        if r.get("draft") or r.get("prerelease"):
            continue
        m = TAG_RE.match(r.get("tag_name") or "")
        if not m:
            continue
        if best is None or compare_versions(m.group(1), best) == 1:
            best = m.group(1)
    return best


def is_old_version(app, latest):
    if not app or not latest:
        return False
    return compare_versions(app, latest) == -1


# ----------------------------------------------------------------------- zip

ZIP_RE = re.compile(
    r"https://github\.com/(?:user-attachments/files|[\w.-]+/[\w.-]+/files)/\d+/[^\s)>\]\"'<]*?\.zip(?=$|[\s)>\]\"'<?#])",
    re.I,
)


def has_zip(text):
    return bool(ZIP_RE.search(text or ""))


def zip_present(issue, comments):
    """A GitHub attachment link ending in .zip in the issue body or in a comment BY THE ISSUE AUTHOR."""
    author = ((issue.get("user") or {}).get("login") or "").lower()
    if has_zip(issue.get("body")):
        return True
    for c in comments:
        if ((c.get("user") or {}).get("login") or "").lower() == author and author and has_zip(c.get("body")):
            return True
    return False


# ------------------------------------------------------- description / errors

_PLACEHOLDER_RE = re.compile(r"^\(?(?:one short sentence helps most|optional|no response|_no response_)\)?\.?$", re.I)
_DESC_HEAD_RE = re.compile(
    r"^\s*(?:#{1,6}\s*)?(?:\*\*|__)?\s*(?:description|what were you doing[^\n*]*?\?)\s*:?\s*(?:\*\*|__)?\s*:?\s*(.*)$", re.I
)
_ERR_HEAD_RE = re.compile(r"^\s*(?:#{1,6}\s*)?(?:\*\*|__)?\s*(?:error lines|errors?|cause)\s*:?\s*(?:\*\*|__)?\s*:?\s*$", re.I)
# a line that starts a section: a heading, a bold line, a bold label ("**What happened:** text"), a bare "Description"
# line, a table row, a details tag or a rule
_SECTION_RE = re.compile(
    r"^\s*(?:#{1,6}\s+\S|\*\*[^*\n]+\*\*|__[^_\n]+__\s*$|description\s*:?\s*$|\||<details|---+\s*$)", re.I
)


def _sections(body):
    """[(heading line, [content lines])] after the marker is taken out. A code fence belongs to the section it is in."""
    text = split_marker(body)[0]
    out = []
    cur = None
    in_fence = False
    for line in text.splitlines():
        if line.strip().startswith("```"):
            in_fence = not in_fence
            if cur is not None:
                cur[1].append(line)
        elif not in_fence and _SECTION_RE.match(line):
            cur = (line, [])
            out.append(cur)
        elif cur is not None:
            cur[1].append(line)
    return out


def _meaningful(lines):
    for line in lines:
        s = line.strip()
        if not s or s.startswith("```") or s.startswith("<!--") or _PLACEHOLDER_RE.match(s):
            continue
        return True
    return False


_QUOTE_RE = re.compile(r"^\s{0,3}>")


def _quoted_part(lines):
    """The lines of a description section as the person wrote them. The app puts the description in a blockquote (each line
    "> text"): then it is the quoted lines up to the first unquoted non-empty line, with the quote marks taken off. Lines that
    do not start with a quote (the older form) are returned as they are."""
    first = next((l for l in lines if l.strip()), None)
    if first is None or not _QUOTE_RE.match(first):
        return lines
    out = []
    for l in lines:
        if not l.strip():
            out.append("")
        elif _QUOTE_RE.match(l):
            while _QUOTE_RE.match(l):
                l = re.sub(r"^\s{0,3}>\s?", "", l)
            out.append(l)
        else:
            break
    return out


def description_empty(body):
    """True when the body has a "Description" section (a heading line "Description", or the app's older prompt line
    "What were you doing...") and nothing the person wrote is under it. False when there is text, and also False when
    the body has no such section at all (nothing can be judged then)."""
    for head, lines in _sections(body):
        m = _DESC_HEAD_RE.match(head)
        if not m:
            continue
        same_line = m.group(1).strip().strip("*_ ")
        if same_line and not _PLACEHOLDER_RE.match(same_line):
            return False
        return not _meaningful(_quoted_part(lines))
    # a bare prompt line without any heading style, followed by text
    return False


def has_error_lines(body):
    """True when the body has an "Error lines" (or "Errors" / "Cause") section with something in it."""
    for head, lines in _sections(body):
        if _ERR_HEAD_RE.match(head) and _meaningful(lines):
            return True
    return False


# ------------------------------------------------------------- bot comments

def tag_of(name):
    return "<!-- %s%s -->" % (TAG_PREFIX, name)


def is_bot_comment(comment, name=None):
    body = (comment or {}).get("body") or ""
    return (tag_of(name) in body) if name else ("<!-- " + TAG_PREFIX) in body


def comment_time(comment):
    return parse_time(comment.get("created_at"))


def parse_time(s):
    return dt.datetime.fromisoformat(s.replace("Z", "+00:00"))


INTRO = "This is the project's helper, an automatic account. "

TEXTS = {
    "old-version": INTRO + "This report comes from app version {app}, and the newest published version is {latest}. "
                   "Please update the app to {latest} and try again. If the problem is still there on {latest}, "
                   "add a comment with what you see. This issue stays open meanwhile.",
    "duplicate": INTRO + "Another open issue carries the same signature as this one: #{other}, the oldest of them. "
                 "It may be the same problem. Nothing is closed because of this; a maintainer will look at both.",
    "needs-info": INTRO + "This report does not say what happened. Please add a comment with what you were doing "
                  "and what you saw, even one short sentence helps. This issue stays open.",
    "needs-zip": INTRO + "The log zip is needed to look into this, and it is not attached yet. Please attach it: "
                 "drag the saved asoftware-logs zip into a comment on this issue. If it does not arrive, "
                 "this issue closes in 3 days.",
    "closed-no-zip": INTRO + "The log zip did not arrive, so this issue is closed as not planned. "
                     "It can be reopened at any time by attaching the zip in a comment.",
}


def with_tag(name, **kw):
    return TEXTS[name].format(**kw) + "\n\n" + tag_of(name)


# --------------------------------------------------------------------- plans

class Plan:
    def __init__(self):
        self.add = []        # label names
        self.remove = []
        self.comments = []   # (tag name, text)
        self.close = False

    def add_label(self, name, have):
        if name not in have and name not in self.add:
            self.add.append(name)

    def empty(self):
        return not (self.add or self.remove or self.comments or self.close)

    def describe(self):
        parts = []
        if self.add:
            parts.append("add " + ", ".join(self.add))
        if self.remove:
            parts.append("remove " + ", ".join(self.remove))
        for name, _ in self.comments:
            parts.append("comment " + name)
        if self.close:
            parts.append("close as not planned")
        return "; ".join(parts) or "nothing"


def label_names(issue):
    return {(l["name"] if isinstance(l, dict) else l) for l in issue.get("labels") or []}


def marker_labels(m):
    out = ["report:" + m["kind"]]
    if m["system"] != "none":
        out.append("sys:" + m["system"])
    if m["mode"] != "none":
        out.append("mode:" + m["mode"])
    if m["app"]:
        out.append("app:" + m["app"])
    return out


def plan_event(issue, comments, latest, open_issues, now=None):
    """What to do after an issue was opened or edited, or a comment was written (workflow 1)."""
    plan = Plan()
    m = parse_marker(issue.get("body"))
    if not m or "pull_request" in issue:
        return plan
    have = label_names(issue)
    done = {n for n in TEXTS if any(is_bot_comment(c, n) for c in comments)}

    for name in marker_labels(m):
        plan.add_label(name, have)

    if is_old_version(m["app"], latest):
        plan.add_label("old-version", have)
        if "old-version" not in done:
            plan.comments.append(("old-version", with_tag("old-version", app=m["app"], latest=latest)))

    if m["sig"] != "-":
        same = sorted(
            (o for o in open_issues
             if o["number"] != issue["number"] and not "pull_request" in o
             and (parse_marker(o.get("body")) or {}).get("sig") == m["sig"]),
            key=lambda o: o["number"],
        )
        if same:
            plan.add_label("duplicate?", have)
            if "duplicate" not in done:
                plan.comments.append(("duplicate", with_tag("duplicate", other=same[0]["number"])))

    if m["kind"] not in NO_NEEDS_INFO:
        body = issue.get("body")
        if description_empty(body) and not has_error_lines(body):
            plan.add_label("needs-info", have)
            if "needs-info" not in done:
                plan.comments.append(("needs-info", with_tag("needs-info")))
        elif "needs-info" in have and "needs-info" in done:
            plan.remove.append("needs-info")

    if m["zip_req"] and "needs-zip" in have and zip_present(issue, comments):
        plan.remove.append("needs-zip")
    return plan


def plan_schedule(issue, comments, now):
    """What to do about one open issue whose marker asks for a log zip (workflow 2). `now` is passed in."""
    plan = Plan()
    m = parse_marker(issue.get("body"))
    if not m or not m["zip_req"] or issue.get("state") == "closed" or "pull_request" in issue:
        return plan
    have = label_names(issue)
    if zip_present(issue, comments):
        if "needs-zip" in have:
            plan.remove.append("needs-zip")
        return plan

    reminders = [c for c in comments if is_bot_comment(c, "needs-zip")]
    if not reminders and "needs-zip" not in have:
        if now - parse_time(issue["created_at"]) >= ZIP_WAIT:
            plan.add_label("needs-zip", have)
            plan.comments.append(("needs-zip", with_tag("needs-zip")))
        return plan

    if reminders and "needs-zip" in have and not any(is_bot_comment(c, "closed-no-zip") for c in comments):
        if now - comment_time(reminders[0]) >= CLOSE_WAIT and comments and is_bot_comment(comments[-1]):
            plan.comments.append(("closed-no-zip", with_tag("closed-no-zip")))
            plan.close = True
    return plan


# ------------------------------------------------------------------- GitHub

class Gh:
    def __init__(self, repo):
        self.repo = repo

    def api(self, path, method="GET", fields=None, lists=None, check=True):
        cmd = ["gh", "api", "-X", method, "-H", "Accept: application/vnd.github+json", path]
        for k, v in (fields or {}).items():
            cmd += ["-f", "%s=%s" % (k, v)]
        for k, vs in (lists or {}).items():
            for v in vs:
                cmd += ["-f", "%s[]=%s" % (k, v)]
        r = subprocess.run(cmd, capture_output=True, text=True, encoding="utf-8")
        # a label made a moment ago is sometimes not known yet where it is used (HTTP 422): wait and ask again
        for wait in (2, 5, 10):
            if r.returncode == 0 or "HTTP 422" not in (r.stderr or "") or not check:
                break
            time.sleep(wait)
            r = subprocess.run(cmd, capture_output=True, text=True, encoding="utf-8")
        if r.returncode != 0:
            if check:
                raise RuntimeError("gh api %s %s failed: %s" % (method, path, r.stderr.strip()))
            return None
        return json.loads(r.stdout) if r.stdout.strip() else None

    def pages(self, path):
        out, page = [], 1
        sep = "&" if "?" in path else "?"
        while True:
            chunk = self.api("%s%sper_page=100&page=%d" % (path, sep, page))
            out += chunk
            if len(chunk) < 100:
                return out
            page += 1

    def issue(self, n):
        return self.api("repos/%s/issues/%d" % (self.repo, n))

    def comments(self, n):
        return self.pages("repos/%s/issues/%d/comments" % (self.repo, n))

    def open_issues(self):
        return [i for i in self.pages("repos/%s/issues?state=open" % self.repo) if not "pull_request" in i]

    def releases(self):
        return self.pages("repos/%s/releases" % self.repo)

    def existing_labels(self):
        return {l["name"] for l in self.pages("repos/%s/labels" % self.repo)}

    def ensure_labels(self, names, existing):
        for name in names:
            if name in existing:
                continue
            color, desc = label_spec(name)
            self.api("repos/%s/labels" % self.repo, "POST", {"name": name, "color": color, "description": desc}, check=False)
            existing.add(name)

    def add_labels(self, n, names):
        if names:
            self.api("repos/%s/issues/%d/labels" % (self.repo, n), "POST", lists={"labels": names})

    def remove_label(self, n, name):
        self.api("repos/%s/issues/%d/labels/%s" % (self.repo, n, urllib.parse.quote(name, safe="")), "DELETE", check=False)

    def comment(self, n, text):
        self.api("repos/%s/issues/%d/comments" % (self.repo, n), "POST", {"body": text})

    def close_not_planned(self, n):
        self.api("repos/%s/issues/%d" % (self.repo, n), "PATCH", {"state": "closed", "state_reason": "not_planned"})


def apply_plan(gh, n, plan, existing_labels):
    gh.ensure_labels(plan.add, existing_labels)
    gh.add_labels(n, plan.add)
    for name in plan.remove:
        gh.remove_label(n, name)
    for _, text in plan.comments:
        gh.comment(n, text)
    if plan.close:
        gh.close_not_planned(n)


def cmd_event(args):
    gh = Gh(args.repo)
    issue = gh.issue(args.issue)
    if "pull_request" in issue or not parse_marker(issue.get("body")):
        print("#%d: no marker (or a pull request), nothing to do" % args.issue)
        return 0
    comments = gh.comments(args.issue)
    latest = latest_release_version(gh.releases())
    plan = plan_event(issue, comments, latest, gh.open_issues())
    print("#%d (newest release %s): %s" % (args.issue, latest, plan.describe()))
    if not args.dry_run:
        apply_plan(gh, args.issue, plan, gh.existing_labels())
    return 0


def cmd_schedule(args):
    gh = Gh(args.repo)
    now = dt.datetime.now(dt.timezone.utc)
    existing = None if args.dry_run else gh.existing_labels()
    for issue in gh.open_issues():
        m = parse_marker(issue.get("body"))
        if not m or not m["zip_req"]:
            continue
        comments = gh.comments(issue["number"])
        plan = plan_schedule(issue, comments, now)
        if plan.empty():
            continue
        print("#%d: %s" % (issue["number"], plan.describe()))
        if not args.dry_run:
            apply_plan(gh, issue["number"], plan, existing)
    return 0


def main(argv=None):
    ap = argparse.ArgumentParser(description=__doc__.split("\n")[0])
    sub = ap.add_subparsers(dest="cmd", required=True)
    e = sub.add_parser("event")
    e.add_argument("--repo", required=True)
    e.add_argument("--issue", type=int, required=True)
    e.add_argument("--dry-run", action="store_true")
    e.set_defaults(fn=cmd_event)
    s = sub.add_parser("schedule")
    s.add_argument("--repo", required=True)
    s.add_argument("--dry-run", action="store_true")
    s.set_defaults(fn=cmd_schedule)
    args = ap.parse_args(argv)
    return args.fn(args)


if __name__ == "__main__":
    sys.exit(main())
