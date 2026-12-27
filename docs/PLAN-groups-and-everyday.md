# People who come together, and people you see anyway

Built in version 0.4. This is the thinking behind it. It covers two ways Closer misreads real life:

1. **Bundles.** We often know people as a couple, a family or a group of friends, not one by one.
2. **Everyday people.** With a partner or a close colleague, contact happens by itself. Counting it says nothing.

Both come from one idea in sociology. Scott Feld (1981) called the things that bring people together again and again **foci**: a family, a workplace, a club. A shared focus explains why some people come as a bundle, and why some contact needs no effort. Closer's original case is the third one: people with whom you share no focus any more, so somebody has to reach out.

| | Shared focus | What needs care |
|---|---|---|
| A friend in another town | None | Being in touch at all. *What Closer does today.* |
| A couple, a family, the old gang | They share one, you visit it | Being in touch with **them**, as a unit |
| Partner, children at home, close colleague | You share it daily | Time for **each other** inside the contact you already have |

## 1. Bundles

**The word.** The best match is **primary group** (Charles Cooley, 1909): a small group with close, lasting ties, such as a family or a circle of friends. *Clique* is the network-analysis term but sounds unkind, and *household* leaves out friends. We say "primary group" or **group** in documents. On screen it is just their names: "Sofie & Jonas".

**How it would work**

- A group is one row, one ring and one goal. Its members stay separate people underneath, with their own numbers, chat names and history.
- Someone can be in several groups, and can also have a goal of their own. By default a member has none, so nobody is asked for twice.
- "We met" on the group counts for everyone in it. Untick whoever was not there.
- **What closes the ring** is the real question, and it differs:
  - *Couple or family:* contact with one is contact with all. News travels.
  - *Group of friends:* it takes at least two of them, in a meeting, a call or a message you log. A text to one of them is not an evening with the gang. At first only meetings counted; in use that turned out too strict. *What counts* can still be set to visits.
  - So one switch per group: **"One counts for all"**, on for two people, off for more, always changeable.
- A reminder names the group. Its Call button rings whoever you last spoke to.

**Watch out for**

- One person can vanish inside a group: you speak to Sofie for years and never to Jonas. We show it on the group's page (last contact per member) and do not nag.
- What others write in a group chat is ignored. What you write counts for each person in it, up to ten people including you: a message to twelve is not contact with each.
- We found no good research comparing closeness built one-on-one with closeness built in groups. A well-known observation is that one conversation holds about four people before it splits (Dunbar 1995).

**In the code:** a group is a row in the `person` table with `isGroup` set, plus a `membership` table. Goals, pausing, Everyday and reminders therefore work for groups without a second system. Contact stays stored per person; `domain/Groups.kt` works out what a group shows.

## 2. Everyday people

**The word.** Communication research separates **routine** maintenance (what living or working together does by itself) from **strategic** maintenance (what we do on purpose) (Dainton & Stafford 1993). Proposal: call these people **Everyday** in the app.

**What would be different**

- **No counting.** No days, no ring that opens, no "it's been". Their ring stays whole.
- **No recording.** Calls and messages with them are not stored at all. "Buy milk" says nothing about a marriage, and a log of a partner's contact is the most sensitive data Closer could hold.
- **One optional intention:** time for just the two of you, about every so often. Off unless switched on. It asks once, "Time for you and Sofie?", then stays quiet.
- Calendar events with them are ignored, unless you mark one as time together.

**Why this shape:** among 49 married couples, those who spent a larger *share* of their time together talking were more satisfied and felt closer. That is a small snapshot and not proof of cause, but it points at what happens within the time, not at how often people meet.

**The moment that matters** is when the shared focus ends: a new job, a child moving out, retirement. Contact that came by itself stops, and nobody decided it. Then one tap moves the person from Everyday to an ordinary goal. We found no study measuring how fast work friendships fade after a job change; this follows from Feld's idea and from what is known about friendships without contact.

**Not every colleague belongs here.** Only people the user chooses to add.

**In the code:** `everydaySince` on a person or group, checked where contact is read and where dates are worked out. A family at home is simply a group that is Everyday.

## Calendar

Built in version 0.7. It needed both of these first: otherwise every meeting with a colleague would count as a visit, and one family dinner would become four entries. The user links an event to a person or group, because titles rarely say who was there. Closer only ever asks, since a plan is not proof of a meeting.

## Decided

1. **One counts for all** for couples and families, with the switch per group.
2. **Everyday people can have the "time for you two" reminder.** It is off until switched on.
3. **The app avoids a noun altogether.** A person's page gets one line, *Together with*, where you add whoever they usually come with. The row then simply reads "Sofie & Jonas". A larger bunch can be given its own name, such as "The Bergs". "Group" stays the word in documents, and in the app only if a noun cannot be avoided.

## Sources

Seen as abstracts or summaries, except where marked.

- Feld 1981, *The Focused Organization of Social Ties*, [doi:10.1086/227352](https://doi.org/10.1086/227352)
- Cooley 1909, *Social Organization*, [chapter 3, Primary Groups](https://brocku.ca/MeadProject/Cooley/Cooley_1909/Cooley_1909_03.html)
- Dunbar, Duncan & Nettle 1995, [size and structure of conversational groups](https://link.springer.com/article/10.1007%2FBF02734136)
- Dainton & Stafford 1993, *Routine maintenance behaviors*, Journal of Social and Personal Relationships 10(2)
- 2021, [Time spent together in intimate relationships](https://pmc.ncbi.nlm.nih.gov/articles/PMC8320759) (**abstract and discussion read**)
