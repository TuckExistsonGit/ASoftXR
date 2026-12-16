# Issue triage

Automation for the issues of this repository. Python 3, standard library only; GitHub is reached through the `gh` CLI
(`GH_TOKEN`). Tests: `cd tools/issue-triage && python -m unittest`.

| File | What it does |
|---|---|
| `triage.py event` | After an issue is opened or edited, or a comment is written (`.github/workflows/issue-triage.yml`): labels from the marker, old-version hint, duplicate hint, needs-info, `needs-zip` taken off when the zip came. |
| `triage.py schedule` | Every 30 minutes (`.github/workflows/issue-triage-zip.yml`, also by hand): the reminder for a missing log zip and the one close. |
| `backfill.py` | Labels for older issues without the marker (`.github/workflows/issue-backfill.yml`, by hand, `apply` false by default). Labels only. |

Nothing is closed except an issue whose marker has `zip-req`, that got the reminder, and that has had no comment after the
reminder for 3 days. Every comment of the helper ends with a hidden tag `<!-- asoft-triage:NAME -->` and is written once.

## What the app must write

The last non-empty line of the body of every issue the app opens (every link, whatever its kind):

    <!-- asoft-report v1 kind=<crash|setup|app|describe|works|port|port-status|rooted> system=<ios27|macos|ios16|watchos|none> mode=<rooted|rootless|none> app=<versionName> sig=<12 lowercase hex or -> [zip-req] -->

`zip-req` only when the person was told to attach a log zip. `app` is letters, digits and `. _ + -` (`0.1.9.3-dev`), or
`unknown`. Unknown keys are ignored; a value outside the lists, a `sig` that is not 12 lowercase hex digits or `-`, or a
missing `kind` makes the marker malformed (the issue is then handled as one without a marker).

Only the last non-empty line of the body counts, and only when it is not quoted (does not start with `>`): a marker
anywhere else, in the person's description above all, is text. The kinds `port` (a port request), `port-status` (the status of
a port the phone has, from the rooted mode's "how did it go" report) and `rooted` (the same report for a phone with no port)
always have `mode=rooted`, `system=none` and `sig=-`; they get the labels `report:port`, `report:port-status` and
`report:rooted`, and never `needs-info` (nor does `works`).

`fixtures/markers.txt` lists marker lines both sides must agree on: `test_triage.py` parses them, and the app's
`ReportMarkerTest` rebuilds each one with `ReportMarker.line`.

The body outside the marker, for the needs-info check (not for `kind=works`, `port`, `port-status`, `rooted`):

- A line `Description` (also accepted: `## Description`, `**Description**`, `**Description:**`), and under it what the
  person wrote. The app writes it as a blockquote (every line `> text`, an empty one `>`; `<!--`, `-->`, tags and the words
  `asoft-report` / `asoft-triage` are made harmless), so nothing in it can be a heading, bold line, table, `<details>` or rule:
  the description is the quoted lines up to the first unquoted non-empty line. The older form, unquoted text up to the next
  heading, bold line, table, `<details>` or rule, is still read. Nothing there (or only an HTML comment, a placeholder like
  `_No response_`, or empty quote lines) counts as empty. A body with no such heading is not judged.
- A heading `Error lines` (also accepted: `Errors`, `Cause`) with the error lines below it (a code fence with something in it).
  If this section has content, the issue is not marked needs-info even when the description is empty.

A log zip counts when the issue body, or a comment by the issue's author, holds a link
`https://github.com/user-attachments/files/<id>/<name>.zip` or `https://github.com/<owner>/<repo>/files/<id>/<name>.zip`.

## Versions

The newest published release whose tag is a plain version (`v0.1.9.3`) is "the newest version". Drafts, pre-releases, data
kits (`hosted27-kit-...`), test builds (`test-976-sysmem`, `v0.1.6-mali1`) and tags of any other form (for example a Windows
launcher with its own tag naming) are not taken. Versions compare as numbers part by part; a suffix such as `-dev` is dropped.

## Labels

`report:crash|setup|app|describe|works|port|port-status|rooted`, `sys:ios27|ios26|ios16|watchos|macos`, `mode:rooted|rootless`, `app:<version>`,
`old-version`, `duplicate?`, `needs-info`, `needs-zip`; the backfill also uses `port-request`, `rooted-report`, `gpu-check`.
Missing labels are created with the colours of the table in `triage.py`.
