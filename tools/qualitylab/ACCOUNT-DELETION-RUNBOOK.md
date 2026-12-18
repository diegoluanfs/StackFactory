# Account deletion operational acceptance — NOT deployed

This is a manual administrative runbook, not an automatic deletion implementation.
Use only verified disposable accounts for acceptance; never test against a real player's data.
No Firebase production rules, user records or billing entitlements have been modified.

## Request and scope
1. Check the public deletion form in a private window without authentication.
2. Monitor the support inbox and Firestore account_deletion_requests. Verify the requesting UID and requester ownership; never ask for passwords or OTPs.
3. Confirm full shared Lumis account deletion versus StackFactory-only data removal. Explain effects on linked games and purchased items. Keep a minimal restricted audit record of the request and actual processing.
4. Before deletion, prevent that UID from writing new data using the authorized backend and security rules; confirm any required retention with the data controller. Do not disable or delete an unrelated account.

## Inventory and processing
Inspect the deployed Firebase project and Lumis Core schema first. Client code identifies players/{uid} with nested telemetry and progress, referral_attributions and referral code documents, and account_deletion_requests/{uid}. Client code is not a complete server inventory.
- List all documents, subcollections, references to UID, linked applications, backups and storage objects.
- Confirm actual ownership, legal retention and cross-game dependencies. Do not delete the inviter or referred user's independent account.
- For full account deletion, coordinate Lumis Core service, Firebase Auth and all associated user data. Use recursive Firestore deletion only against verified owned document roots; deleting a parent document alone does not delete subcollections.
- If using Firebase Delete User Data extension, validate exact project, paths and recursive mode first. It is not a substitute for cleanup of references, external services or shared-account scope.
- Address analytics, platform and purchase records according to their actual deletion/retention capabilities. Do not promise deletion that cannot be performed.
- Confirm removal via independent read-back, revoke sessions as appropriate, record result, communicate completion or any remaining legally required retention. Retain only necessary request evidence.

## Acceptance cases
- Legacy anonymous profile (migration only) and disposable Google/email account.
- Same request submitted twice; network error; owner mismatch.
- Full account versus game-only request; no unintended deletion of other game or user.
- Attempt to read/write another UID denied by deployed rules.
- Auth and data no longer accessible after completed full deletion; no recreation by pending workers.
- Telemetry-only opt-out leaves account and progress intact; older unbound requests never delete a new UID.
- Public form notification and support follow-up tested.

References:
https://firebase.google.com/docs/extensions/official/delete-user-data
https://firebase.google.com/docs/auth/admin/manage-users
https://support.google.com/googleplay/android-developer/answer/13327111
