---
name: app-update-qa
description: Quality checklist before shipping a feature update of this Android app: made-up test data, screenshots, native checks, privacy.
---

# Check an update before it ships

1. List every part of the request; tick each one off at the end.
2. Write tests for each new feature (made-up data only), plus edge cases: empty states, the same event twice, offline, two phones syncing.
3. Run the full suite. Change old tests only when the behaviour change is intended, and say so.
4. Screenshot every new screen in light and dark mode at phone size and look at them: fix overflow, small text and crowding.
5. Time anything that runs on start or on every save; keep it well under 100 ms.
6. Native parts (widgets, notifications, background work): compile them, use only what Android allows there, and give every PendingIntent its own request code.
7. Have the reviewer agent read the change.
8. In the final note, say plainly what couldn't be tested on a real phone.
