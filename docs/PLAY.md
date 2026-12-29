# Submitting to Google Play

A try with every feature kept. The likely obstacle is reading texts and the call log, which Google mostly reserves for default phone, SMS and assistant apps. Describe the app as it is: a wrong declaration can cost the whole developer account.

## Order

1. Open a Play Console account. A new personal account has to run a closed test before production (reported as at least 12 testers for 14 days); internal testing takes up to 100 people.
2. Put `app/src/main/assets/privacy.txt` on a public web page, with the developer's name and a contact address added. Once this repository is public, a page in it will do.
3. Under *Actions > Release > Run workflow*, choose the branch. The bundle is the artifact `play-bundle`. From any branch but `main`, nothing is published.
4. Create the app. **Before the first release**, under app signing, choose to use your own key and upload the one in `closer.jks`, following Play Console's instructions. With a key made by Google, the Play version cannot update the app people already have: they would have to back up, uninstall and restore, and lose what a backup leaves out.
5. Upload the bundle to **internal testing** first, and fill in the declarations below. Play may ask for approval even there.
6. Install from Play on a Samsung with Auto Blocker on, and on one that already has Closer, to see that it updates and keeps its history.

The app ID is `io.github.au2mater.closer`. Once used on Play it belongs to that account. Every upload needs a higher `versionCode`.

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

## Other forms

- **Data safety:** Google counts data as collected when it leaves the device. Nothing does, so none is collected or shared. A backup is a file the user saves. Read the form's current definitions before answering.
- **Notification access:** used to note who wrote in a known chat app, and when. Content is not kept.
- **Battery (`REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`):** Google limits this to certain kinds of app and may reject it separately. If so, open the phone's battery settings instead and drop the permission; reminders may then come late.
- **App access:** no login. Tell reviewers that calls and texts only show for people added from the phone's contacts.

## If the answer is no

Reply once with the facts above if the reviewer misread something. Otherwise choose between a Play version without SMS and the call log, and the Galaxy Store.
