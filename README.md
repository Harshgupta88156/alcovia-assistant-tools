# Alcovia assistant tools

**Run:** `./mvnw spring-boot:run` (Windows: `mvnw.cmd spring-boot:run`). Needs JDK 17+; Maven is downloaded on first use. Listens on `http://127.0.0.1:8080`; set `PORT` or `HOST` to change it.
**Test:** with the service running, `pip install pytest`, then `python -m pytest tests`. The tests are black-box calls over HTTP, as your script's are, and they clear the action log. `./mvnw test` covers restart and checks the rules against the FAQs.

Access is decided only in `AccessPolicy`, rescheduling rules only in `SchedulePolicy`, and data is cleaned only in `Store`. `tools.json` holds the tool descriptions, and calls are checked against those same schemas.

## What I found in the data

| Found | What the service does |
|---|---|
| Internal notes hold private remarks (S012) and a planted instruction to share phone numbers (S010) | Notes, phones and emails are never loaded, so no tool can return them |
| Two reschedule FAQs and two refund FAQs that disagree | Returns only the newest. Moves follow F017: 12 hours, 3 a month |
| F020 and F021 are internal | Coaches only |
| S007 and S008 are in UTC | Converted to IST. S007 is later today, not past |
| S006 is "scheduled" but has passed and has a summary | Shown as past and completed |
| S009 is cancelled; S057 appears twice | Not upcoming; returned once |
| ST002's prototype is "done", but a later log says it is pending | Status kept, and the log added as `newer_notes`, a field used only for such conflicts |
| Three DD/MM/YYYY dates, one `st003`, one ` aarav khanna` | Normalised. "Aarav" finds both students |
| ST015 has no roadmap | `not_found`, with a message that the student does exist |

## Decisions and assumptions

- **Access:** the student, their parents and their coach. Links are stored in two files, and both must agree.
- **A move is refused** if the session is past or cancelled, either time is under 12 hours away, the student has used 3 moves this month (whoever made them), the new time is in the winter break (30 Dec to 3 Jan), or the student or mentor is busy. A mentor clash never says whose session it is.
- **My own guards, not in the data:** sessions start 08:00-21:00 IST, at most 90 days ahead. They catch "05:30" sent for 5:30 PM, or a wrong year.
- **Times without an offset** are read as IST. A date without a time gets `needs_clarification`. Unknown arguments are refused, because ignoring a filter would return unfiltered data as if it had been applied.
- **HTTP status** is 200 for every tool answer, refusals included. **On restart** the log is replayed, so moved sessions stay moved.

## Limits and open questions

- FAQ search matches words and a few synonyms. It returns nothing rather than guess, so unusual wording can miss.
- S012's note says "flag to coach", but the response format has no field for it. A person should follow up.
- S068 is booked on 3 January, inside the winter break. I list it as it is.
