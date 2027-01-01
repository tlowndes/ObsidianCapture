# Flight Deck

Flight Deck (v2.0.1) is a personal capture and daily-planning app that writes straight into an Obsidian vault. The notes stay ordinary markdown, so Obsidian, and whatever syncs the vault, remain the source of truth. It needs no Obsidian plugin.

The phone app is labelled **Flight Deck**. It is the daily home screen: what to do next, what is due, what to read, and the small loops (focus, habits, weather, calendar, jobs) that otherwise live in separate apps. A Windows desktop app in `desktop/` (window title **Flight Deck**) shares the same vault, with its own Deck, tasks, projects, reading and quick capture.

On Android a save writes a temporary file beside the note and then swaps the names, so a half-written note is not what sync copies. If that swap is interrupted, the next read puts the previous note back. A save or an assistant message that cannot finish is kept on the phone and tried again later. The same thing is not queued twice.

## Writing into the vault

On Android, the first-run welcome asks for the vault root (the folder that contains `.obsidian`) with the system folder picker, then checks it and says what it found. The app keeps a persistent read/write grant. On Windows, pick the same folder in Settings; the app reads and writes it as a normal directory.

Defaults below match a vault laid out as `01 - Inbox`, `03 - Projects` and `99 - Meta`. The projects folder and the images folder can be changed in Settings. Every other path is fixed. Flight Deck data notes live in `99 - Meta/Flight Deck/`. Until those files are moved, the app still reads and writes the old `99 - Meta/` copy when that is the one on disk. Daily Brief, Email, Inbox and Shared list stay where the box scripts write them.

| What | Where | Format |
| --- | --- | --- |
| Quick tasks | `01 - Inbox/⚡ Quick Task.md` | Open tasks under `## Active`. Done ones move to `99 - Meta/Flight Deck/Task archive/yyyy-mm.md`, one note per month; older ones may still be under `## Archive`. A task is `- [ ] #task …`, with optional `📅 YYYY-MM-DD`, `⏱ 15m` and `🔁 every week` (Tasks-plugin markers). |
| Tasks in other notes | Any other note in the vault | The same `- [ ] … #task` line. Ticked in place. A task added from search goes under the note's `## Tasks`, or at the end if that heading is missing. A plain line goes at the end. |
| Read It Later | `01 - Inbox/ReadItLater Inbox/` | One note per page, in the same shape as the Obsidian read-it-later plugin: frontmatter `status` (`unread`, `read` or `archived`) and `saved`, then `[[ReadItLater]]` and the article (or just the link if the page could not be fetched). YouTube links are saved as video notes. Archive moves the file to `ReadItLater Inbox/Archive/`. |
| Assistant notes | `01 - Inbox/<Title>.md`, or `01 - Inbox/Capture <date>.md` | A long ramble tidied into one note (frontmatter `created`, `source: tower`, then the note, then your own words folded in a `> [!quote]- Transcript` callout). A short leftover line goes to `Capture <date>.md`. |
| Projects | `03 - Projects/<Title>/<Title>.md` | Frontmatter (`type`, `status`, `created`, `area`, `tags`), a title, `## Summary`, and `## Log` linking to `<Title> - Log.md`. Log entries are newest-first `### ` headings. Photos are embedded as `![[…]]`. |
| Photos | `99 - Meta/Assets` | JPEG, long side at most 1600 px. |
| Habits and Drinks | `99 - Meta/Flight Deck/Habits.md` | A habit list, a water goal, a `## Drinks` list (once edited), and a dated log table. Edit the list in Obsidian. Created with starter habits if it is missing. |
| Stuck menu | `99 - Meta/Flight Deck/Stuck menu.md` | `## Quick`, `## Medium`, `## Long`, each line `- ☕ Make a proper coffee · 5 min`. Created with starters if missing. |
| Focus log | `99 - Meta/Flight Deck/Focus log.md` | `- YYYY-MM-DD HH:mm · task · N min`. |
| Day receipts | `99 - Meta/Flight Deck/Day receipts/yyyy-mm.md` | A heading per day with the receipt in a code block. `Total words.md` beside it holds the words for TOTAL. |
| Job applications | `02 - Area/Work/Job Hunt/Applications/` | One note per application, `type: application`, from `99 - Meta/Templates/(TEMPLATE) Application.md` when that template is present. |
| Home layout and calendars | `99 - Meta/Flight Deck/capture-config.json` | Card order, hidden cards, and Proton ICS links. Other keys in the file are left alone. Synced with the vault, so the phone and any other device that reads this file share them. |

Task scans skip `99 - Meta`, the Read It Later inbox, dot-folders, and the vault's Templates and Templater folders. Code blocks are skipped, so a `tasks` query is not treated as a task. Only notes changed since the last look are read again.

Ticking a recurring task creates the next occurrence the way the Tasks plugin does (`every day`, `every 2 weeks`, `every monday`, `every weekday`, and `when done` to count from the tick). On the phone this stays switched on. The desktop Settings screen can switch it off. Done Quick Tasks move to that month's note in `99 - Meta/Task archive/` with a `✅` date. Tasks in other notes are ticked where they are. Cancelling a task (weekly review) rewrites the line as `- [-] … ❌ date` and keeps it.

### Obsidian Sync

Every write is a read-modify-write of the part the app owns, so edits made in Obsidian are kept. It is written to sit alongside Obsidian Sync, which syncs the phone's vault while the Obsidian app runs and merges edits made in two places:

- Just before saving, the note is read again. If it changed in the meantime (a sync landed), the app redoes its change on the new copy instead of writing over it.
- Each save is written in one go and read back, so a half-written note is never left for the sync tool to pick up. On the desktop, the file is swapped in from a temporary file beside it.
- A project log entry is found by its heading and text, and a summary is only replaced when it still matches what was on screen. A changed entry or summary is left alone.
- Tasks are matched by their exact line, so a task changed in Obsidian is never overwritten.

## Android

Four destinations: **Deck**, **Tasks**, **Vault**, **Hangar**, with **＋** in the middle for Quick Capture. Read later and Projects open from Vault. Search and Settings sit on the Deck and Tasks top bars. Minimum Android 10.

### Deck

The home screen. A Low / Med / High energy pill (it resets to Med each morning) changes the day: Low prefers tasks of 15 minutes or less; High shows three Then tasks instead of two.

The day is a Now / Then / Late queue. Late tasks wait in a collapsed Late pill and never jump Now.

- **Daily Brief**: a quiet optional pill while Daily Brief is on in What's on screen. Off hides it everywhere.
- **Launch Pad**: a contextual strip near leave-by.
- **Now**: the current task, with Start focus, Done and Later.
- **Then**: the short queue after Now.
- **Late**: overdue tasks, folded until you open them.
- **Also today**: calendar, meals and people, each honouring its Off switch.
- **Ticket Rail**: shown only while it is on and not empty.

Weather sits under the header, with leave-by when the next event has a place.

### Capture

Quick Capture is three modes:

- **Task**: adds to Quick Task, with Today / Tomorrow / a picked date, a time estimate and a repeat.
- **Read later**: fetches the page and saves a full article, or the link alone if the fetch fails.
- **Note**: one line on `01 - Inbox/Inbox.md`.

There is no chat tab. Claude, when you turn it on in Settings, is used for the Daily Brief, print summaries and similar background jobs.

### Daily Brief

The 60-second brief lives in `99 - Meta/Daily Brief.md` (written by the box; the app does not move it). Read shows a calm opener, weather and hard stop, up to three picks with a tiny first step, Coming up, the Email card when the note has one, the TLDR card when the note has one, and two or three clean links. Listen plays one script with a transcript, including the Email and TLDR chapters. Tracking queries are stripped from links for display. The older `Briefing.md` flow is retired in the app.

### Tasks

Every open `#task` in the vault. Views are **Today**, **Later** and **Chores**, matching the Deck queue. Late tasks wait behind the Late line. Tick targets are generous. Tick, reschedule or remove, each with Undo.

### Read

The Read It Later inbox as Unread, Read and Archived, with search. Swipe right to mark read or unread, left to archive (long-press for the same menu). Articles open in a reader with a progress bar, Aa for text size and serif or sans, and the place you got to is remembered. Long-press a paragraph to highlight it; highlights are kept as `> ` quotes under `## Highlights`. Leaving an unread article asks whether you have finished it (Mark read, Archive or Keep unread). No `status` counts as unread. Archive moves the note, with Undo.

### Projects

Folder notes under the projects folder, grouped Active, Paused, Ideas, and Done (folded). Sort by last updated or A–Z, and search. Status (`active`, `paused`, `idea`, `done`; `shelved` counts as done), Work or Personal, and type (`claude`, `concept`, `idea`) are the note's frontmatter. A project opens onto its summary, its next checkbox, a newest-first log (text and photos, camera or gallery; unsent text is kept as a draft), and, when the note has them, Changelog, Decisions and Links. A `github.com/owner/repo` link in the note, together with the GitHub token from Settings, shows the last push, open pull requests and the latest release.

### Screens opened from Deck or Settings

- **Focus**: a countdown in a notification. Pause, then finish. Finishing writes the session to the focus log and can tick the task it was started from.
- **Hangar** (the ⌂ on Deck, or long-press the app icon): a sheet that pulls up over the Deck, with your tools as tiles. Small tools for getting out the door, so Deck itself never grows. A Right now card on top shows the one thing that needs you, and you can do it there. The tools you add are listed underneath with their status. Edit reorders or hides them, and Pin puts a tool on the home screen as its own icon. When you need to leave within half an hour, Right now shows the leave-by time first.
- **Did I?** (in Hangar): a "Cleared to leave" pass for checks like meds, door and hob. Start checks asks one question at a time, and each yes logs the time with Undo. Log shows today's stamps. Checks live in `99 - Meta/Flight Deck/Did I checks.md` (emoji, name, then an optional question after a ·), and each day is logged in `99 - Meta/Flight Deck/Did I/YYYY-MM-DD.md`. There's a home-screen widget you tick from, and a Quick Settings tile that stamps one check (Door by default; tap "Quick tile" in Did I? to change it).
- **Home Did I?** (in Did I?, with Sensory Dial's Home Assistant connection): tap "Link to the house" to let a lock, door sensor or smart plug answer a check, e.g. the door is `locked` or the hob plug is under 5 W. Linked checks show the house's live answer on the pass, and one that comes true today is logged at the time HA says it changed, marked `· auto` (`- 08:39 · Door · auto`). Pick your HA person, and if a linked check is still not done after you've left home, it buzzes once. The link is kept on the check's line: `- 🔥 Hob · Is the hob off? · ha sensor.hob_plug_power < 5`. It checks every 15 minutes in the background and whenever Did I? opens.
- **Launch Pad** (in Hangar, or tap a `flightdeck://launch` NFC tag by the door): the leave-the-house checklist for your next event today. Kit chips at the top toggle kits; there is no sideways swipe. Packed items fold, and a tap undoes one item. **Edit kits** is its own screen.
- **Heads Up** (in Hangar): buzzes at 10, 5 and 1 minute before a leave-by time, a calendar event or the end of Focus, each with its own vibration. Pick the stages and quiet hours (21:00 to 07:00) in its settings. A Focus buzz opens a switch view with what's next, a one-line "Where I was" note (saved to `99 - Meta/Flight Deck/Where I was.md`) and one "5 more min". It can also buzz at 21:00 to open Night Pad.
- **Night Pad** (in Hangar, or `flightdeck://night`): the evening version of Launch Pad. It reads tomorrow's first event and forecast and takes you through Charge, Bag and Wear one at a time, from the Charge and Wear sections and the When rules in `99 - Meta/Launch Pad kit.md` (older kits get those sections added once). When it's done it offers an alarm that leaves you an hour (or 30, 45 or 90 minutes) before the leave-by time, set in your clock app. Bag items ticked at night show as ☾ packed last night in the next morning's Launch Pad. From 19:00 it's Hangar's Right now card.
- **Pocket Pass** (in Hangar, Finding things): the codes you always hunt for, like your NHS number, car reg, Wi-Fi password, gym door code and booking refs. Copy puts a code on the clipboard (marked sensitive). Tap a code to show it full screen, and a Wi-Fi code shows a join QR. 🔒 codes stay dotted until tapped (switch on Fingerprint for 🔒 codes to ask for a fingerprint or the screen lock first), and a booking with a 📅 date goes after that day. Codes live in `99 - Meta/Pocket Pass.md`, which is left out of Flight Deck's search so they never reach Claude. Refill, Last Seen and the Did I? logs are kept out the same way; a search that would have found one says to open it from Hangar.
- **Last Seen** (in Hangar, Finding things): snap where you put something, pick what it is (car, keys, parcel…), add a word like "Bay 41", and it's saved with the time and the place. Search with "where's my…", tap for the photo and a Walk there map link, and Found moves it down. Found things clear after 30 days. Kept in `99 - Meta/Last Seen.md`, photos in `99 - Meta/Last Seen/`.
- **Return Radar** (in Hangar, Finding things): return-by dates for parcels, counted down in days, soonest first. Share an order or delivery email to Flight Deck and it fills in the shop, the item and the return window it mentions, or add the item, the shop, when it arrived and the return window (14, 28 or 30 days, or a date). Each return steps through Packed, Dropped off (with a photo of the receipt) and Refund in. It buzzes at 09:00 three days before and on the day, and a return due within 2 days shows in Right now. Kept in `99 - Meta/Returns.md`.
- **Cool-off** (in Hangar, Day to day): a wait before impulse buys. Add the thing (or share its shop page and pick Cool-off), and when the 48 hours are up (or 24 hours, or a week) it buzzes once and asks: buy it, wait 48 hours more, or let it go. Letting go adds to a "not spent this month" total. Anything with a link has its price checked about twice a day while it cools, shown as "now £39, was £45", and a drop buzzes once. Kept in `99 - Meta/Flight Deck/Cool-off.md`.
- **Refill** (in Hangar, Day to day): counts your meds down from your Did I? ticks (Meds by default, one off per tick, skipped days don't count). Ordered marks it on its way, Picked up adds the new box (28 by default), and tapping a med corrects the count. It buzzes at 09:00 a week before you'd run out, and a med to reorder shows in Right now. Kept in `99 - Meta/Flight Deck/Refill.md`.
- **Waiting Mode** (in Hangar, Day to day): stuck in a queue? The Quick Settings tile offers three things instead of scrolling: a task tagged ⏱ 5m or #quick (tap to tick it), an unread article under 5 minutes, or one minute of slow breathing (in 4, out 6). Shuffle swaps them.
- **Errand Run** (Start a run, at the top of Errands): your @place errands as one run, every stop with something waiting, nearest first from where you are. Packed Return Radar parcels add a Post Office stop (tag it `@postoffice` in Places). Ticking an item ticks its task, a parcel is marked dropped off, and Start run opens your maps app with the stops in order.
- **Ticket Rail** (in Hangar, under At the desk): prints tasks as tall tickets on the pocket printer, to hang on a rail by your desk. Up to five overdue or due-today tasks print under the morning Daily Slip (a switch turns this off), and any task's edit sheet has Print ticket. Each printed task gets a `🆔 hom042` id in its line. When it's done, spike the ticket and scan its QR (in Ticket Rail, or with the phone camera via `flightdeck://clear/<id>`) to tick it off, with Undo.
- **Receipt Quest** (in Hangar, under At the desk; Android): one small side quest a day on the pocket printer, like "Photograph something older than you". It prints under the Daily Slip (a switch turns this off) or on its own, and Swap picks another until it's printed. Scan its QR when you've done it (in Receipt Quest, or with the phone camera via `flightdeck://quest/<date>`), with Undo. Quests live in `99 - Meta/Flight Deck/Receipt quests.md`, one bullet each, and each day goes in `99 - Meta/Flight Deck/Receipt quest log.md` (`- 2026-12-30 · Look up · done 14:20`). A quest rests for 30 days before it comes round again. Add it in Settings › What's on screen.
- **Print now from Next Step** (Windows): Next Step, the email tray app, opens `flightdeck://print?note=…&task=…`. Flight Deck on the PC (started if it isn't running) finds that open task, prints its ticket on the Daily Slip printer, gives it its rail id, and says so in a Windows notification. If the printer can't be reached, nothing is written and the task waits for the morning run.
- **Sensory Dial** (in Hangar, under At the desk): turns the room down in one move through Home Assistant. Three levels, Normal, Low and Shelter, dim the lights, start brown noise and set the phone to Do Not Disturb. The knob on the desk is an IKEA STYRBAR for now; the screen has the same three buttons for when you're away from it, and a week of turned-down minutes. Every change is logged quietly to `99 - Meta/Sensory log.md` (`- 2026-11-20 14:02 · Low · 12 min`), read from HA's history. The HA package and setup steps are in `tools/sensory-dial`.
- **Stuck? Pick one.**: Quick, Medium and Long from the stuck menu. Start runs that item as a focus timer. Add your own lines; they are written into the note.
- **Habits**: the full water counter, streaks and this week's dots. The habit names live in the note.
- **Weekly review**: the last seven days: tasks done, overdue tasks to move to next Monday, one long-overdue task to drop, the notes waiting in `01 - Inbox` (Open in Obsidian, File into a project, or ✓ to stop showing one; ticks are kept in `capture-config.json`), Migrate when a new month has begun, and next week's tasks and bills. Also opened from the Sunday reminder.
- **Shut down** (the evening line on Deck, or the 21:00 nudge): what's left today and anything that slipped before (Tomorrow, a date, or drop), then the evening check-in, then Night Pad for tomorrow when it's in Hangar. Each step is skipped when there's nothing to do.
- **Jobs**: open applications by follow-up date, closed ones (Rejected, Withdrawn) underneath. Add a job, or change status and the next date. Statuses are Shortlisted, Applied, Interview, Offer, Rejected and Withdrawn.
- **Search** (the magnifying glass on Deck and Tasks): one search across notes, tasks, tools and settings.
- **What's on screen** (Settings, or Customise in Hangar): one place to switch Deck cards and Hangar tools on or off.
- **Daily Slip** (the receipt on Deck): today's printout for a Bluetooth pocket thermal printer (built for the Phomemo M02 Pro, 48 mm at 300 dpi; any BLE printer that takes ESC/POS raster should work). It shows the day, the weather, today's Proton events with a month grid, overdue, today's and tomorrow's to-dos with blank lines, and a daily sudoku. Each part has a switch, the preview updates as you go, and the printer is picked once from a scan. Nothing is written to the vault.

### Share sheet

The app is in the Android share sheet. A shared link, or a link with only a short caption, is fetched and saved to Read It Later, then the app closes. Any other shared text opens Quick Capture as a Note.

### Widgets

The widget picker shows **Today's tasks**, **Quick capture** (add a task or save a link in a small sheet) and **Did I?**. Next step, Read It Later, Tasks & Read It Later, Capture, Chores and Shopping leave the picker unless one is already on a home screen; Settings › Show every widget puts them back.

### Reminders

Scheduled with WorkManager (they survive a reboot, and may fire a few minutes late). Each has Snooze 1h. One morning nudge at 08:00 says how many tasks are due today and the first event, and opens Deck. One evening nudge at 21:00 opens Shut down. The weekly review is Sunday 19:00. The separate due-today alert is gone; its count is in the morning nudge. Heads Up warns once, 10 minutes before, unless Settings › Reminders is set to Three (10, 5 and 1).

## Windows

Compose Desktop, installed per user from an MSI named Flight Deck (called Vault Capture up to 1.34; the same upgrade code means it replaces the old install, and Start with Windows is moved across on first start). The window is titled Flight Deck and uses the phone's colours. Closing it leaves the app in the system tray. A second launch brings the running window forward. Start with Windows is a Settings switch.

The sidebar is four destinations: **Deck**, **Tasks**, **Vault** and **Hangar**, plus Settings. Ctrl+K opens search. Ctrl+N opens Quick Capture (Task, Read later, Note). Ctrl+R re-reads the vault.

- **Tasks**: the same vault-wide `#task` list, grouped Overdue, Today, Tomorrow, This week, Later and No date, or in note order. Add a task in the box; a typed date such as `fri` or `25 oct` is taken as the due date. Tick, reschedule or remove, with Undo.
- **Deck**: the same Now / Then / Late queue as the phone, in two columns. Late tasks do not jump Now. Weather and energy sit in the header. Also today, Launch Pad and recent vault notes sit on the right.
- **Projects**: the phone's quiet list (Active, Paused, Ideas, Done folded) beside the open project. The status icon or ⚙ opens a menu for status, Work or Personal, and type. The detail has the tickable next step, the summary, the GitHub line (with the token from Settings), and Log, Changelog, Decisions and Links tabs. Photos come from a file, a drop or the clipboard.
- **Read later**: the inbox beside the reader. J and K move through the list, E archives, M marks read. Hover a paragraph and click to highlight it. Reading position is remembered.
- **Find a note**: search, then add a task or a line.
- **Quick capture**: a small always-on-top window from the global shortcut (Ctrl+Shift+Space by default; the other choices are in Settings). A link on the clipboard opens it in link mode, with a preview of the page. A task can have Today, Tomorrow or a picked date, a time estimate, and a repeat (Daily, Weekly, Monthly, or Custom… in a panel beside it). Escape or a click away dismisses it. Windows keeps Win+Space for switching keyboard language, so the shortcuts leave the Win key alone.

Both apps write the same notes, so a task captured on Windows shows up on Deck.

## Setup

1. Install the Android app or the Windows MSI (or run either from a debug build).
2. Pick the vault root, the folder that contains `.obsidian`. On Android the welcome screen asks on first run; change it later in Settings › Vault.
3. Optional, Android only, all on the Settings screen:
   - **Claude**: optional, for the Daily Brief and similar jobs. The key is encrypted with the Android Keystore.
   - **GitHub token** (`github_pat_…`) for the activity line on a project, stored the same way. Read access to the linked repos is enough.
   - **Proton Calendar.** In Proton Calendar on the web: Settings › Share › Share with anyone, Full view, then paste the `.ics` link. Name it and pick a colour. Links are saved in `99 - Meta/Flight Deck/capture-config.json` and fetched read-only. Deck keeps the next seven days and refreshes every 30 minutes while it is open.
   - **Reminders**, the times above.
   - **Cards on home**, **Weekly review** and **Habits** open those screens.
   - **Notes used** shows the projects folder, the images folder, and the fixed paths.
4. Allow notifications if you want reminders, coarse location if you want weather, and the microphone if you want dictation.
5. On Windows, Settings also holds the quick-capture shortcut, start with Windows, the recurring-task switch, the weather town, a GitHub token (encrypted for your Windows account), and the projects and images folders (the same defaults as the phone).

## Building and installing

Open this folder in Android Studio, let it sync, then Run on a phone, or build the APK. Use a JDK from 17 to 26 to run Gradle (CI uses 21). Java 25 is fine. The Android app is only part of the Gradle build when `ANDROID_HOME`, `ANDROID_SDK_ROOT` or `sdk.dir` in `local.properties` is set, so a machine that only builds the desktop app can do so without the Android SDK.

```
./gradlew :core:test testDebugUnitTest   # unit tests
./gradlew assembleDebug                   # app/build/outputs/apk/debug/app-debug.apk
./gradlew :desktop:packageMsi             # Windows MSI (run on Windows)
```

Debug builds are signed with the committed `app/debug.keystore` (store and key password `android`, alias `androiddebugkey`), so a build from any machine or from CI installs over any other. The version both apps show is `captureVersion` in `gradle.properties` (currently 2.1.0). A two-part version such as `2.0` becomes MSI `2.0.0`; a three-part version such as `2.0.1` is used as-is, because an MSI version needs three numbers. Bump `versionCode` in `app/build.gradle.kts` for an Android release as well.

The unit tests cover the note formats the app reads and writes (tasks and recurrence, project notes, Read It Later, habits, jobs, sorting, the calendar, weather and the weekly review), so a change that would mangle a note fails here first.

GitHub Actions (`.github/workflows/build.yml`) runs the tests and builds a debug APK on Ubuntu, then the MSI on Windows, for pull requests, pushes to main, and version tags. Both files are uploaded as workflow artefacts and kept for 7 days (a failed test report is kept for 3 days). The APK is named `FlightDeck-<ref>-<sha>.apk`. Pushing a tag such as `v1.7` also creates a GitHub Release titled `Flight Deck v1.7`, with the APK and the MSI attached (`FlightDeck-v1.7.apk` and `FlightDeck-v1.7.msi`). If that release already exists, the files are replaced on it. Run the workflow by hand with a release tag to rebuild and re-attach. Clean up artifacts (`.github/workflows/cleanup-artifacts.yml`) deletes older artefacts every week, and can be run by hand.

## Repo layout

- `core/`: the vault, the note formats and the edits, shared by both apps. Plain Kotlin, and where the unit tests live.
- `app/`: the Android app (Jetpack Compose). Package `uk.tomlowndes.capture`.
- `desktop/`: the Windows app (Compose Desktop): window, tray, global hotkey, MSI packaging.
- `design/`: HTML mockups of the phone and desktop UI. `render.sh`, `render2.sh` and `render-desktop.sh` re-render the PNGs.
