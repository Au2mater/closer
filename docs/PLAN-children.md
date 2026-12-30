# People you reach through someone else

For children in the family, such as nephews and grandchildren, and for anyone else without a phone of their own. Built as described here, after three reviewers went through the draft separately. What they changed is at the end.

## The idea

A child has no phone, so writing is not a small step; it is no step at all. The principle stays: start with the smallest thing that reaches them. For a child that is being there, usually when the family is together. What sets them apart is not their age but that **you reach them through someone else, and mostly by being there**. The app therefore never asks for age or relationship.

"A ladder is climbed by two." With a child, you do the climbing, and their parents hold the ladder. The child and the parents decide how far up it goes.

| Rung | Stored as | For an adult | For a child |
|---|---|---|---|
| 1 | TEXT | Write | Send something: a card, a picture, a parcel |
| 2 | CALL | Call | Talk, with a parent's help |
| 3 | MEET | Meet up | See them, usually with the family |
| 4 | DO | Do something for them | Something of your own: a day out, a sleepover |

Same four rungs, same order, other words, and a different start. A parcel never stands in for a visit; a day out does.

## Decided with the user

1. Brothers and sisters share a row and a ring by default (an ordinary group, *One of them is enough*, however many they are). A ring for one alone stays possible.
2. A big family dinner counts. "Just you and them" is only ever a suggestion.
3. For those far away, *Stay close from afar* lets talking and sending count.
4. The children are **not** members of their parents' group: a day at the park would close the sister's ring, and a call to her would close theirs. They have a row of their own, linked by *Reach them through*.

## On screen

- **Plus button:** a dialog, *Someone in my contacts* or *Someone without a phone* ("A child, for example").
- **One new screen:** names, and "Who do you reach them through?", one of the people already in Closer or someone else from Contacts. The latter gets no goal, so choosing them starts no reminders.
- **Goal screen:** starts at *See each other, every 3 months* (`Counts.VISITS`). *Reach them through* is a line there, also for a contact without a number. Tapping a child's name opens their name, birthday (no year) and *Emil has a phone now*.
- **Home:** "Plan something with Emil & Ali?", *Plan* and *Message Sara*. Messaging her rests the invitation like *Not today*; the ring stays open.
- **Their page:** chip "Every 3 months · through Sara"; buttons *Message Sara*, *Call Sara*, *Plan*, *Been in touch*.
- **Been in touch:** *We met*, *We did something, just us*, *We talked*, *I sent something*. A chip *Sara too*, off at first. While it is on, only *We met* and *We talked* can be tapped, as only those are the same for both. On Sara's page the chip says *Emil & Ali too*. Deleting it on one page leaves the other alone.
- **Next step:** one only, "Maybe something, just you and them? You could ask Sara." with *Fine as it is* and *Plan*.
- **Birthdays:** the line under the face from two weeks before instead of one. No extra reminder.
- **Growing up:** *Emil has a phone now* links a contact, one child at a time. History stays, the usual ladder applies.

## Data

Two columns on `Person`, database version 11. No new table and no new kind of contact.

- `via`: null for everyone you reach yourself; otherwise the id of whom to ask, or 0 if nobody is chosen. Stored on each child. A group is reached through someone if everyone in it is.
- `birthday`: `--01-12`, only where there is no contact card with one.

`PersonState.reach` is whom the buttons go to, `lead` is still who a message or call is credited to. Keeping those apart is what stops a call to Sara from closing the children's ring.

## What the review changed

Agreed by the reviewers: the chip off at first and limited to what is the same for both; *has a phone now* for each child instead of the row; no goal for someone who is only in between; one next step instead of a ladder of them; *Reach them through* for contacts without a number; a third sibling does not switch off *One of them is enough*.

Taken from a single reviewer, because rules the app already has asked for it: an invitation rests after messaging the parent, a birthday is greeted by going off to them, and one typed first name is not matched to somebody else's surname in the calendar.

Raised by one and left out: asking "Did you say hello to Maya?" after calling her parent, and dropping "through Sara" from the chip.

## Left out on purpose

Gift lists, ideas by age, milestones, a "child" label.
