# Closer on iPhone

Not built yet. This is the plan for the first iPhone version. Replacing the phone app is left out: it is a later project of its own, and nothing here may depend on it.

**The aim:** the same calm app, complete without any setup. An iPhone lets Closer notice less by itself, so it asks one light question where Android would have known. Each permission or automation the user adds takes a question away.

## What the first version does

| | Android today | iPhone, first version |
|---|---|---|
| Rings, goals, groups, ladder, *See every day*, pause | yes | the same |
| Birthdays, holidays, one invitation a day | yes | the same |
| Calendar plans and *Did you meet?* | yes | the same |
| *Message* and *Call* | opens the chat or the dialer | the same, chats by phone number |
| Messages you receive in chat apps | noticed | noticed with an automation, from iOS 27 |
| Messages you send | texts, and replies typed in a notification | asked: *Did you say hello?* |
| Phone calls | noticed | asked after *Call*: *Did you talk?* Otherwise *Been in touch* |
| The year before install | read from the phone | one question when adding someone |
| *They wrote last* | for ordinary texts | left out, since replies are never seen |
| Beeper | yes | left out |

## Decisions

**One code base.** The rules of Closer live in `domain`, and two copies would drift apart. So Kotlin is shared, also the screens, and only what talks to the phone is written twice.

All libraries in use have an iPhone build, checked in December 2026: Room 3, the SQLite driver, lifecycle, navigation, Compose with Material 3, coroutines and serialization. **WorkManager has none**, so the daily check needs another shape (step 3).

**Three parts instead of one:**

| Part | Holds |
|---|---|
| `shared` | `domain`, the database, `Repository`, view model, screens, and small interfaces to the phone |
| `app` | The Android app: notification listener, call log, texts, Beeper, WorkManager |
| `iosApp` | An Xcode project in Swift: start of the app, automation actions, widget |

**iOS 26 and later, iPhone only.** The automation needs iOS 27, and the rest does not.

**No network code, no accounts, no analytics.** An iPhone has no internet permission to leave out, so the promise rests on the code itself and on the App Store label *Data Not Collected*. The database is kept out of iCloud backup, as it is kept out of Google's today.

## The steps

Each step ends in something that works. Step 1 decides how good the app can be, so it comes before any code.

### 1. Try the automation on a real iPhone

From iOS 27, the Shortcuts app can start something when a chosen app sends a notification. Reports differ on how well this works with chat apps. No code is needed to find out: a shortcut that writes the title and the time to a note is enough.

- [ ] WhatsApp, Messenger, Signal, Telegram and Messages: is the title the sender's name?
- [ ] Does it run without asking, with the phone locked, and with previews hidden?
- [ ] What do a group chat, a missed call and a reaction look like?
- [ ] Does it still run after a restart, and after a week?
- [ ] Can one shortcut cover several apps, and be shared by link?

**Decides:** if names come through without asking, go on as planned. If not, drop step 5. What is left is a good reminder app with logging by hand, and it is worth deciding again whether that is worth building.

### 2. Share the code, with Android unchanged

The largest piece of groundwork, and useful even if the iPhone version stops here. No iPhone is needed.

- [ ] Move `domain` to `shared`. Replace `java.time` with `kotlinx-datetime`; it is used in most files there.
- [ ] The Islamic calendar behind Eid has no shared version. Put it behind a function with one answer for each phone, and test that both give the same dates.
- [ ] Take Android out of `Repository`. It uses `Context` for permissions, the SIM country and the log, and `Uri` for a picked contact.
- [ ] Put these behind interfaces: address book, calendar, contact sources, reminders, opening a chat or a call, and what the phone allows.
- [ ] Let calendar entries have text as their number. Android uses whole numbers, an iPhone does not.
- [ ] Move the database and the screens.
- [ ] Let the release workflow run the tests in `shared` too, and start for a raised version as before.

**Must not change:** the app ID `app.relate`, the database file name and the schema history. Otherwise people lose their data.

**Done when** all 236 tests pass, and a new version installs over 0.31 on a phone with real history and shows the same.

### 3. Complete, without any setup

The first version to live with. It asks for contacts and notifications, and nothing else.

- [ ] **Adding people** with the iPhone's own contact picker. Sharing only a few contacts must be enough. The contact's identifier goes where the Android lookup key is now.
- [ ] **One question when adding someone:** *When were you last in touch?* with *This week*, *This month*, *Longer ago* and *Not sure*. It sets the ring, and is not shown as a day in the history, because no day is known.
- [ ] **Message** opens WhatsApp, Signal, Telegram or Viber by phone number, or Messages. Other apps open at their front page. As nothing shows which app was last used, let the user choose it once for each person.
- [ ] **Did you say hello?** and the new **Did you talk?** on coming back. One question at a time, asked once, and not after two days, as now.
- [ ] **Honest words:** *Last noted 16 days ago* where nothing is noticed automatically.
- [ ] **Back up and restore**, in the same file format. A backup from Android finds its contacts again by phone number, so changing phones keeps the history.
- [ ] **Country for holidays** from the phone's region, changeable in the settings. An iPhone app can no longer read it from the SIM card.
- [ ] **Feels at home:** swipe to go back, the iPhone's date picker and share sheet, large text, VoiceOver.

**Reminders are the hard part.** Android wakes Closer each day and it decides then. An iPhone promises no such moment, so reminders are planned ahead:

1. A plain function in `domain` works out the coming four weeks, as if no contact happens. Same rules: one person a day, two reminders for a goal, at least three days apart.
2. Closer hands that plan to the phone, with room to spare under the limit of 64 waiting notifications.
3. Whenever Closer runs, it notes which ones have been shown and replaces the rest. It runs when opened, when a button on a reminder is tapped, when an automation reports something, and when the phone allows it in the background.

The function can be tested on any computer, and should agree with what Android does day by day. Two small differences remain: a reminder can come although you were in touch unseen, and a birthday reminder can stay past midnight.

**Done when** two weeks of daily use bring no reminder that breaks the rules above.

### 4. Calendar

- [ ] Ask for access the first time someone taps *Plan*, and say why. An iPhone has no "read only" for calendars, so say that Closer never changes anything by itself.
- [ ] *Plan* opens the iPhone's own event screen. It reports what was saved, so there is no need to guess the new entry as on Android.
- [ ] *Did you meet?*, *From calendar*, guests, and choosing calendars.
- [ ] Say in the app that a Google calendar must be added under the iPhone's own calendar accounts.
- [ ] Entries can get a new number when they are synced. If one is gone, look for the same title and time before giving up. Titles are still never stored, so this only works while Closer has the entry in memory; otherwise it asks again.

**Done when** a planned coffee in a Google calendar leads to *Did you meet?*, also after it was moved.

### 5. Noticing messages

Only if step 1 went well.

- [ ] An action *Note a message* that takes a name, a time and an app. It runs without opening Closer.
- [ ] **The text never reaches Closer.** The shortcut passes on the name and the time only. If missed calls must be sorted out by their text, that happens inside the shortcut.
- [ ] The matching from Android, including *Link a chat name*. A group chat carries the group's name, so it matches nobody and does not count.
- [ ] A ready-made shortcut, and a page under *Access* that explains it in three steps. A shared automation arrives switched off, so the last step is always the user's.
- [ ] *Access* shows when something last came in, for example *Last message noted yesterday*. An automation can stop without a word, and then this is the only sign.

**Done when** a WhatsApp message to a locked phone closes the ring, and someone who is not a developer can set it up alone.

### 6. Widget and Siri

What an iPhone does better, and a natural place to meet Closer without opening it.

- [ ] A widget for the Home Screen with today's invitation, *Message* and *Been in touch*. On a day without one: *Nothing for today*. It must follow the same choice as the home screen, never a second opinion.
- [ ] A small one for the Lock Screen that hides the name while the phone is locked.
- [ ] "I talked to Mum" to Siri.

### 7. Out to people

- [ ] TestFlight with five to ten people, for at least one month, since most goals are longer than a week.
- [ ] App Store texts: what Closer notices, and what it does not. Nobody should expect it to see their calls.
- [ ] A workflow that builds and tests the iPhone app on GitHub's Mac machines.

**Ask the testers:** did you log by hand after the first week? Did the questions feel like help or like nagging? Did you set up the automation, and does it still run?

## What could go wrong

| Risk | What we do |
|---|---|
| The automation does not work with chat apps | Step 1 finds out before any code |
| People tire of logging, and the rings stop being true | The widget and Siri make it one tap; ask the testers |
| Too many questions | At most one each time Closer opens, as now. A question left unanswered does not come back |
| Moving the code breaks the Android app | Step 2 is released to Android by itself first |
| The shared screens feel foreign on an iPhone | Judge it in step 3. The screens can be rewritten in Swift without touching the rest |
| Apple changes the automation | Steps 3 and 4 stand without it |

## What is needed

- An iPhone with iOS 27, for step 1.
- A Mac with Xcode, from step 3. Step 2 needs neither.
- A paid Apple developer account, from step 3 to stay installed on a phone for longer than a week, and for TestFlight.
- Two decisions from step 3 on: the name in the App Store, as *Closer* may be taken, and a permanent app ID for the iPhone.

## Left out on purpose

The phone app replacement, a companion on the Mac, Beeper, iPad and Apple Watch, and syncing between phones. Contact detection stays behind one interface, so a later source of calls can be added without changing the rest.
