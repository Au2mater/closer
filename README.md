# Closer

An Android app that helps you stay close to friends and family. Pick someone, choose how often you want to be in touch, and it notices when you call, write or meet, and invites you to say hello when it is time.

![Screens](docs/screens.png)

It records when, how and with whom, never what was said, and has no internet permission. [Privacy policy](PRIVACY.md).

Why it exists: the [manifesto](MANIFESTO.md), and the [evidence behind it](docs/PHILOSOPHY.md).

## What it sees

| | Received | Sent | History before install |
|---|---|---|---|
| Phone calls, SMS, MMS | yes | yes | yes |
| WhatsApp, Messenger, Signal, Telegram, Beeper and others, RCS chats | yes, from notifications | only replies typed in the notification | no |
| The same, if you use them through Beeper | as above | yes, if allowed | what you sent in the last 30 days |

Chat apps keep their messages private, so muted chats and messages you send there go unseen. Tap **Note** for those, or allow *Beeper* under *Access* if you use it. A call counts once you talked for more than 20 seconds; missed calls and shorter ones never do. Short calls that version 0.46 or earlier had noted are taken out once, as far as the phone still knows how long they were.

**Message.** Opens the chat with that person in the app you last wrote in: WhatsApp, Signal, Telegram and Viber, if they added themselves to the contact card. Others open at their front page, and without a chat app it is an ordinary text. Come back within two days with nothing seen meanwhile, and Closer asks once: *Did you say hello?* *Yes* counts as a message from you.

**Group chats.** What others write there never counts. What you write counts for everyone in it you follow, if the chat has at most ten people including you. This works for picture and group texts (MMS), and for chats through Beeper.

**Access.** Everything Closer reads can be turned off and on under *Settings > Access*. Off, it is no longer read, and what came from it can be deleted as well. Android's own permission stays, so turning it on again asks nothing; it can be taken away in the phone's settings.

**Beeper.** Optional, and only offered if it is installed. Closer reads when you wrote and to whom, not the text, and not what others send: that already comes in as notifications. Kept is one entry a day for each chat: who, when and in which app. It looks at most 30 days back, and only at the newest 50 messages of chats that were active since the last look. Chats and members are matched by name; people you do not follow are ignored. Beeper calls this interface experimental. If it changes, everything else keeps working.

**One person, many names.** Phone numbers and names linked in the phone's Contacts are used automatically. If someone goes by another name in a chat app, choose it under *Edit > More options > Link a chat name* on their page; that also credits messages already seen. Closer never asks who a name belongs to.

**Goals.** Someone is due that many days after the last contact: weekly, every other week, monthly, every 3 months, twice a year, or any number of days up to a year, under *Edit > More options > Exactly*. After adding someone, *Done* leads to their page, with *Message* ready. Turn off *Remind me to be in touch*, under *Edit > More options*, to have no goal: days and history are still kept, but they are never due. Birthdays have their own switch.

**Calls, meetings and messages.** A call, a meeting or something you did for them lasts the whole goal, a message half of it. A message never shortens what a call gave.

**The next step.** Now and then Closer suggests one small step up the [ladder of kindness](MANIFESTO.md#the-ladder-of-kindness) on someone's page, such as *Maybe a call?*, and the invitation on the home screen may say so too, with *Plan* in place of *Call* if it is to meet up. Never an extra reminder.
- A new rung is an addition: a call takes the place of a message now and then, a visit that of either, and the rest goes on in between.
- Only with someone you are steadily in touch with, who takes part as well. A new rung comes after at least three months on the one before, on four days or more; until then the same once more, two months after the last time. If you write and meet but never call, a call can join in too. After a long silence (three months, or twice your goal if that is longer) it starts over from what you use now, so a first hello is never followed by *Maybe a call?*
- *Edit > Stay close from afar* is for someone you want to be close to without meeting up, because they live abroad, for now or for good, or for any other reason. *Not meeting up*, where Closer suggests to meet, turns it on too. From then on it never suggests that: the step after a call is something you do for them, such as a letter or a parcel. A goal of meeting up rests, and is back when you turn it off. *Plan* stays on their page, for a call or a visit. After something in the calendar Closer asks *Were you in touch?*, with *We talked* and *We met* as answers. A group is from afar as soon as someone in it is, until you say otherwise.
- *Fine as it is* ends it for that person. *Edit > More options > Suggest a next step* turns it on again.
- Where there is a lot already, it simply suggests nothing more. How much is much is for the two of you to say, so Closer does not comment on it.
- *Note → I did something for them*, or *I did* where Closer suggests it, is for a meal, a helping hand, a gift or anything else. It is all the same to Closer, and counts as meeting up too. One tap is enough; *Add a few words*, right after or later by tapping it in the history, is only for your own memory. The history then says *Helped with the move*. Only what you did can have words, never a call, a message or a meeting. They are kept as long as the entry, and are part of a backup.
- What is higher up always stands in for what is below it. A day you met needs no call or message, so only the highest of a day is counted, what you never do is not mentioned, and a message from them on that day does not wait for a reply. A goal of calls is met by meeting up, but not by writing.
- Voice notes, pictures and video calls count as messages and calls, since Closer often cannot tell them apart. Groups get suggestions only if *One of them is enough*.

**Together with.** People who come as a couple, a family or a circle get one row and one goal. *One of them is enough* suits couples and families; without it, only what you log for at least two of them together counts, such as a dinner or a group call, or a message you send to a small group chat with them. Everyone keeps their own history, and can also have a goal of their own. On the group page, *Contact via* shows who receives messages and calls. *Upcoming* lists plans and special dates in date order, followed by *People*.

**Someone without a phone.** For children in the family, and anyone else you reach through someone else. *+ > Someone without a phone* asks for their names and, if you like, whom you reach them through, usually a parent. With *Nobody in particular* there are no buttons to message or call, and the rest is the same. Each becomes a new contact on your phone, linked like anyone else; for this Closer may add contacts, and all it ever changes on a contact, theirs or anyone else's, is a birthday you choose. A child who is in your contacts already can be added from there, and *Edit > Reach them through* does the rest. It never asks for age or how you are related. Brothers and sisters added at once share a row.
- The goal starts at *See each other, every 3 months*. Being in touch with the parent does not close their ring. Nor does talking with them or sending something, unless you turn on *Stay close from afar*.
- On the home screen, *Plan* comes first and *Message Sara* second. Tapping the second rests the invitation as *Not today* does, since the rest is up to Sara. It is noted for her only.
- *Note* has *We did something, just us*, *We met*, *We talked* and *I sent something*. *Sara too* notes the second or the third for her as well; on her page it is the other way round. It is off until you tap it. It is not there for someone you see every day, or who is here only to pass things on.
- The one next step is *Maybe something, just you and them?*, after three visits or more within a year, the first at least two months ago. Not if you did so in the past year, and never from afar.
- Under *Edit*, tap a name to choose a birthday, a day and a month, which is saved on their contact, to open that contact, or to say *Emil has a phone now*: add the number to the contact, and from then on they are like anyone else, with the same history. If their contact is not found, Closer offers to save a new one or to choose another. Until then a number on their card is ignored, since it is often a parent's. *Reach them through* changes whom to ask. It is also there for a contact without a number.
- Someone picked from the contacts only to reach them through gets no goal and no birthday reminder, so Closer never reminds you of them. Both can be turned on under *Edit*.

**See every day.** For people at home or at work: no days, no goal, and no new calls or messages stored. What was there is hidden and can be deleted. *Note* has *We made time* and *I did something for them*. An optional invitation suggests making time for them, and either of the two counts for it. Setting a goal again starts from that day, and reads what the phone's own log still has.

**A day to say hello.** *Plan > Say hello* on someone's page is for a message or a call you want to save for a day: choose it, and that is all. There is no time, nothing is put in your calendar, and it works without access to it.
- On the day they are on the home screen with *Message* and *Call*, and one reminder comes at your usual hour, one for everyone together if there are several. It does not matter which way you say hello, or whether it was time by your goal.
- Any hello that day settles it. So does *Not today*, or the end of the day: a day that passed is never brought up again.
- Being in touch before then does not cancel it, since it may be about something on the day itself. It is under *Upcoming* on their page; tap it to remove it, or choose another day under *Plan*.
- Within one round of the goal it takes the place of reminders until then, as a plan in the calendar does.
- It is part of a backup. It is not there for someone you see every day, or someone without a phone with nobody to reach them through.

**Calendar.** Closer reads the calendar store that Samsung Calendar, Google Calendar and others share on the phone, so it needs no sign-in. It never writes to it.
- *Plan > New event* on someone's page opens your calendar app to make one, and below it you can pick one coming up. Either way Closer remembers whom it is with; the title does not matter. A plan within one round of the goal takes the place of reminders.
- When it is over, Closer asks *Did you meet?* on the home screen, and as a reminder if they are due. *We talked* is an answer too, if it was a call. Nothing counts until you say so. *No* is also the answer if the entry was not about them.
- *Note → From calendar* turns an event from the past year into a meeting, or into a call with someone from afar.
- *Calendars*, there and under *Access*, chooses which ones are read. Your own are on from the start; those you can only view, such as one your partner shares or public holidays, are off until you turn them on. Whoever shares a calendar is not taken to be a guest in it.
- Entries that name someone, or have them as a guest, are found by themselves. If one is wrong, tap it on their page while it is still ahead and choose *Not with* and their name; that covers every time it repeats. All-day entries and those with more than ten guests are not guessed at.
- Titles are read when needed and never stored. Only your answers are, by event number, and they are not part of a backup.

**Birthdays.** Birthdays, anniversaries and other dates on someone's contact card show on their page, and under their face from a week before, or two for someone without a phone, since a parcel takes time. On the day there is one reminder, at 9:00 and instead of any other about them, also for people you see every day. *Birthday reminder*, there once there is a date, turns this off for one person: right after adding them, or later under *Edit*. *Edit > Add a birthday*, or a tap on the one that is there, chooses a day and a month. It is saved on the contact, the only place a birthday is kept, and a year that is there stays. If the contact cannot hold it, Closer offers to open it. Other dates are added in the phone's Contacts, and that is also where a birthday is removed. For someone without a phone, going off to call or message the parent on the day is taken as the greeting.

**Holidays.** Choose under *Edit > Holidays* on which holidays you want to greet someone, or under *Settings > Holidays* whom to greet on each; nothing is chosen from the start. On the day you are invited to say hello: a reminder at 9:00, one for everyone together if there are several, and the home screen goes through them one by one. *Not today* skips someone until the next time. For people you see every day, and circles where one is not enough, tapping *Message* or *Call* there is taken as the greeting, and nothing is noted about it. For people you keep together, it is chosen for them as one, and Mother's Day, Father's Day and Valentine's Day for each on their own page. When adding someone, the holidays you chose most for others can be tapped right away. The dates are worked out on the phone, for the country of the SIM card: Christmas is on the 24th in Denmark and on the 25th in Britain. Eid can be a day off from what is announced locally. Hanukkah is its first whole day, after the evening it begins. For any other day, add a date to the contact card.

**One invitation.** The home screen opens with one person at most: a birthday today, until you were in touch, then someone to greet for a holiday, then someone you chose the day to say hello to, then a *Did you meet?* to answer, then someone who is due. An old *Did you meet?* waits behind that. It is whoever you asked to be reminded of today, then someone waiting for your reply, and usually whoever you were in touch with most recently, since that is the easiest hello. The day after a hello it is the turn of whoever has waited longest; after that an easy one again. When you said hello, to them or to anyone else it was time for, that ring closes in front of you, once, and that was it for the day: nobody else moves up. *Not today* is an answer too: the day stays quiet, and that person steps back for a week, or for longer once the reminders ran out. So does someone whose invitation you saw on three days without taking it up; days you do not open Closer do not count. Behind it is a night sky, fuller the more you keep the rhythms you chose, on average over everyone: two people can fill it as well as twenty. Half of it is who you are in touch with now, so a hello brings out a few stars, and half is how it has been going. A plan counts as a hello, and so does a day you chose for one. Whoever is paused, has no goal, is seen every day, or was until recently, or was just added does not make it darker, and a few stars are always there. When there is nobody to invite, a plain line above the faces tells of whatever is nearest to today, at most six days away: *You saw Granddad on Sunday*, or *Dinner with Jonas on Friday* as it is in your calendar. It leaves out messages, and whoever is paused, seen every day or due for a hello without a plan, so it never asks for anything. With nothing to tell there are no words, only the sky.

**Everyone else** is below, by name and always in the same place, as a face in a ring. The fewer you follow, the larger the faces, all of them the same size and gathered in the middle, so one or two people fill the screen as naturally as twenty. After contact that counts, the ring stays closed until it is time again. It then opens a quarter turn and stays there. A neutral outline can mean a reminder is set aside, a plan is in place, or there is no rhythm or contact to show. How many days it has been is only on their own page, and after a month it just names the month: *Last in touch in August*. A screen reader says what the ring shows.

**Reminders.** One person a day at most, the same one the home screen invites you to say hello to. On a day you chose yourself it is whoever you chose it for, and that is not one of the two below. Two per goal, at least three days apart, then no more until you are in touch or change the goal. They are left alone for one round of the goal, at least two weeks and at most two months. After that the home screen invites you to say hello again, until you saw it on three days, and with the same pause in between, after those it has not reminded you of twice yet, and without a reminder. The day after a hello they can come first, if they have waited longest. A reminder offers *Message* first and *Call* next to it, unless the goal asks for calls or meeting up. The second one offers *Less often*. *In 3 days* shows where there is room for it, and always brings one more.

**History.** The last twelve months, one row a day with what mattered most: something you did for them, then meeting, then talking, then writing. Further down, the name stays at the top of the screen; tap it to go back up. Tap a day to see the rest, to delete what you noted, or to say in a few words what you did for them. Months without contact are still there, for the whole year, but several in a row are one line. Each row has a small honey-coloured dot beside it, no two of them alike, in one of four sizes, the same for everyone: small for writing, larger for talking, larger again for meeting, and largest for something you did for them. Nothing older is kept, read or can be added, so goals go up to 365 days. Someone new shows as *Nothing noted yet* until there is something. Someone without contact in that time shows as *More than a year ago*, or as *Nothing that counts* if there is something in the history that does not count toward the goal.

**Updating.** Closer updates when opened and before reminders, at 9:00 and at your own hour. Pull down on the home screen to check for new calls and messages, including Beeper if enabled. If an update is underway, Closer reuses any checks started after the pull. Contacts and calendars refresh when you return to Closer, before reminders and on the first pull after midnight if Closer stayed open. After eight seconds the spinner stops and Closer tells you if it is still checking. New activity appears as it comes in. The curved edge follows the pull while the people stay in place.

**Language.** Danish if the phone's first language is Danish, English otherwise. It follows the phone; there is nothing to choose. What you or others wrote, such as names, notes and calendar titles, stays as it is.

**Pause.** Hides the days and stops reminders until you resume. History is kept.

**"They wrote last"** shows only for ordinary texts, where your replies are visible to the app.

## Install

1. Samsung: Settings > Security and privacy > Auto Blocker > off.
2. Open the APK and allow the install.
3. Turn Auto Blocker on again. Closer keeps working; only the next update needs it off.
4. In the app, tap *Get started*. If access is blocked: App info > ⋮ > *Allow restricted settings*, then try again.

Requires Android 12 or newer.

### From 0.32 or older

Since 0.33 Closer has another app ID and key, so it installs beside the old one instead of over it. Move once:

1. In the old app: *Settings > Back up*.
2. Install the new one, then *Settings > Restore* and choose that file.
3. Allow access again under *Settings > Access*, and check that everyone is there.
4. Uninstall the old one, or both will remind you.

People, goals and history come along. Plans from the calendar, the hour of reminders and what you turned off under *Access* do not.

## Build

JDK 21 and the Android SDK (`local.properties` with `sdk.dir`). On Linux, `scripts/setup-android-sdk.sh` installs the SDK.

    ./gradlew :app:testDebugUnitTest    # tests; screenshots land in app/build/screens
    ./gradlew :app:assembleDebug        # "Closer test", installs beside the real app with its own data
    ./gradlew :app:assembleRelease      # needs closer.jks in the project root

The app ID in `app/build.gradle.kts` has to stay: a new ID would install as a separate app without the history.

`closer.jks` is the signing key and is not in git, and neither is its password, which the build takes from the environment variable `CLOSER_PASSWORD`. An update only installs over the existing app if signed with the same key, so keep both safe, in two places. Raise `versionCode` and `versionName` for each release.

The key is made once, on your own computer. It asks for a password. Do it in an empty folder: where an older `closer.jks` lies, it would add to that one instead.

    keytool -genkeypair -keystore closer.jks -alias closer -keyalg RSA -keysize 4096 -validity 36500 -dname CN=Closer
    keytool -exportcert -keystore closer.jks -alias closer | sha256sum    # its fingerprint; on a Mac: shasum -a 256

GitHub can build it too: once a raised version is on `main`, or when *Actions > Release > Run workflow* is tapped, it runs the tests, signs the app and puts the APK under *Releases*. This needs, under *Settings > Secrets and variables > Actions*, the secrets `CLOSER_JKS` (`base64 < closer.jks`) and `CLOSER_PASSWORD`, and the variable `CLOSER_CERTIFICATE` with the fingerprint. A secret cannot be read back, so it is no backup of the key. The run also keeps a bundle for Google Play: [how to submit it](docs/PLAY.md). For F-Droid, see [docs/FDROID.md](docs/FDROID.md).

## Layout

`domain` goals, matching, wording and languages (plain Kotlin) · `data` Room database, contacts, sources · `notify` chat notifications and reminders · `work` daily check · `ui` Compose screens

How groups and everyday people were thought through: [plan](docs/PLAN-groups-and-everyday.md). And people without a phone: [plan](docs/PLAN-children.md). The calendar is in `data/Calendar.kt` and `domain/Plans.kt`.

Font: Figtree, SIL Open Font License (`app/src/main/assets/figtree-license.txt`).

## Languages

Texts are not in `strings.xml` but where they are used, as `say("Not today", "Ikke i dag")`, from `domain/Language.kt`. Most sentences are put together from names, days and what happened, which each language does its own way, and with both side by side neither can be forgotten. Use a getter, never a `val`, for anything that holds one: the language can change while Closer is in memory. What is stored is never a translated text.

## Licence

[MIT](LICENSE). The font Figtree has [its own](app/src/main/assets/figtree-license.txt).
