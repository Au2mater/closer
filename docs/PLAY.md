# Submitting to Google Play

A try with every feature kept. The likely obstacle is reading texts and the call log, which Google mostly reserves for default phone, SMS and assistant apps. Describe the app as it is: a wrong declaration can cost the whole developer account.

## Order

1. Open a Play Console account. A new personal account has to run a closed test before production (reported as at least 12 testers for 14 days); internal testing takes up to 100 people.
2. The privacy policy is [PRIVACY.md](../PRIVACY.md), at `https://github.com/Au2mater/closer/blob/main/PRIVACY.md`. Change it together with `app/src/main/assets/privacy.txt` and its Danish version `privacy-da.txt`, which the app shows.
3. The bundle is the artifact `play-bundle` of the latest run under *Actions > Release*, kept for 14 days. Later, *Run workflow* makes it again.
4. Create the app. **Before the first release**, under app signing, choose to use your own key and upload the one in `closer.jks`, following Play Console's instructions. With a key made by Google, the Play version cannot update the app people already have: they would have to back up, uninstall and restore, and lose what a backup leaves out.
5. Upload the bundle to **internal testing** first, and fill in the declarations below. Play may ask for approval even there.
6. Install from Play on a Samsung with Auto Blocker on, and on one that already has Closer, to see that it updates and keeps its history.

The app ID is `io.github.au2mater.closer`. Once used on Play it belongs to that account. Every upload needs a higher `versionCode`.

## Store listing

All of it is in `fastlane/metadata/android/en-US`: `title.txt`, `short_description.txt`, `full_description.txt`, and under `images` the icon, the feature graphic and six phone screenshots. The people in them are made up. After a change of design, run the tests and then `node scripts/store-images.js` to draw them again; the texts on them are in that script.

| Field | Answer |
|---|---|
| App or game, price | App, free. A free app cannot be made paid later |
| Default language | English (United States) |
| Category | Lifestyle |
| Contact email | Yours. It is shown publicly, so consider one made for this |
| Website | `https://github.com/Au2mater/closer` |

## SMS and call log declaration

Core purpose:

> Closer helps people stay in touch with friends and family they choose. The user sets how often they want to be in touch with someone. Closer notes when they last called or texted, and reminds them when it is time.

Why the permissions are needed:

> READ_CALL_LOG: Closer reads number, time, duration and direction to find the last real conversation with each person the user added. READ_SMS: Closer reads address, time and direction of SMS and MMS for the same purpose. It never queries the message body. This is the app's main feature: without it, reminders arrive for people the user has just spoken to.
>
> Android offers no narrower way to learn when the user last called or texted a contact. Notifications do not show outgoing calls or texts, or anything from before installation. The app is not a default handler, because it does not replace the phone or messaging app.
>
> All processing is on the device. The app does not request the INTERNET permission. Each source is optional, is explained before Android asks, and can be turned off and its data deleted in the app.

Pick a listed use only if it is true. If none fits, say so in the free text; do not choose caller ID, backup or similar.

A video, if asked for: add a person, open *Settings > Access*, turn on *Calls and texts*, show the explanation and Android's questions, then a call appearing on that person's page.

If asked about contacts:

> READ_CONTACTS: to show and recognise the people the user added. WRITE_CONTACTS: only when the user types the name of someone without a phone, such as a child, which is saved as a new contact, or asks for a new one because it is gone. A birthday the user chooses for someone they added is saved on that person's contact. Nothing else is changed, and nothing deleted.

## Other forms

Suggested answers for 0.35. Whoever submits them vouches for them, so read each question as it is worded that day.

| Form | Answer |
|---|---|
| Privacy policy | The address above |
| Ads | No |
| App access | All functions are available without special access. There is no login |
| Content rating | Category: utility, productivity, communication or other. No to violence, sexual content, language, drugs and gambling. Users cannot talk to each other in the app, and it shares no location. *Message* and *Call* open other apps |
| Target audience | 18 and over. It is not made for children |
| Data safety | Collects or shares user data: no. Google counts data as collected when it leaves the device, and the app has no internet permission. A backup is a file the user saves |
| Government, financial, health | None of these |
| Advertising ID | No |

If there is a field for notes to the reviewer:

> There is no login. To test: tap Get started and turn on Calls and texts. Go back, tap + and choose a contact, set how often to be in touch, and tap Done. If the phone has a call of more than 20 seconds or a text with that contact in the past year, it appears on their page. Without a call log, tap Note to record contact by hand. Notification access is only used to note who wrote in a known chat app, and when.

**Battery (`REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`).** Google limits this to certain kinds of app and may reject it separately. If a form asks:

> Closer checks once a day, on the device, whether it is time to say hello, and shows a reminder at the hour the user chose. Some phones delay this for days. The user can turn on Run in background to prevent that. It is optional, and off by default.

If it is refused, open the phone's battery settings instead and drop the permission; reminders may then come late.

## Release notes

> First version on Google Play. Pick the people you want to stay close to, choose how often, and Closer invites you to say hello when it has been a while.

## If the answer is no

Reply once with the facts above if the reviewer misread something. Otherwise choose between a Play version without SMS and the call log, and the Galaxy Store.
