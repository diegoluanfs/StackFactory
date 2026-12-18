# Lumis Core and Google Play Billing — release acceptance

Status: HOLD. Production branch is not modified. MainActivity mounts LumisStoreCard alongside the read-only CoreProfileCard. It renders a fresh server catalog, purchase and restore when the production policy is approved. The default commercial flag remains false. Debug provides an independent simulated purchase lab; this is not Play checkout acceptance. Local Lumis cosmetic purchases with earned units remain separate.

## Backend prerequisites (not implemented or deployed here)
- Locate the authoritative deployed Lumis Core service and confirm Firebase project, UID and app membership. No backend code is present in the StackFactory repository.
- For lumisVerifyPurchase, derive owner from verified Firebase authentication; never trust a UID or local entitlement supplied by the client. Validate App Check as configured, package, product, purchase token, purchase state, quantity, ownership hash, catalog, revocation and payment status through the Google Play Developer API.
- Persist token-to-owner/product mapping atomically; duplicate notifications and concurrent restores must produce the same entitlement, not a second grant. Do not consume permanent cosmetics. Acknowledge valid fulfilled non-consumable purchases through the backend within Play requirements; handle refunds/revocations and pending-to-completed transitions (RTDN plus reconciliation). Do not acknowledge pending/invalid purchases. Do not log tokens or credentials.
- Provide a support and recovery path for purchases lacking an ownership identifier; do not automatically bind such purchases to the currently signed-in user. Preserve existing entitlements and do not strand users of any earlier version.
- Verify cross-game global cosmetic sharing with the same UID and separate game economies; no real-money conversion or cross-title currency purchase without policy review.
- Inspect and test actual backend scope/deletion before claiming complete account removal.

## Test matrix before enabling paid operations
Use a signed internal-track candidate, license test account and non-admin Firebase test profile. Never use real payment or real player data.
1. Verify that the default candidate rejects direct buy/restore calls before starting BillingClient, across all accounts, not only reviewers.
2. In an approved test build only, validate one-time permanent SKU, actual price in Play UI, successful purchase and restore, interruption/restart, cancellation and pending payment.
3. Switch UID mid-request and test mismatched or missing ownership identifier, wrong SKU, revoked token, duplicate token, concurrent operations and repeated restore.
4. Verify backend grants and acknowledgement, test refund/revocation handling, and ensure no local grant from a cache or pending purchase. Verify shared cosmetic entitlement in CozyPaws with the same UID.
5. Check reviewer account access without personal accounts or payment, and verify real UI routes and supported products. Do not expose a hidden reviewer-only feature.
6. Reconcile Play Console Data Safety (purchase history, applicable user IDs and purposes) and IARC with actual behavior across distributed builds. Do not infer availability from the library alone.
7. Only after acceptance, enable the already-mounted genuine store via sf_billing_compliance_approved in an authorized build. The new store still requires an authenticated non-anonymous UID and a fresh server catalog. Do not ship solely to bypass policy review.

References:
https://developer.android.com/google/play/billing/integrate
https://developer.android.com/google/play/billing/security
https://developer.android.com/google/play/billing/lifecycle/one-time
https://developer.android.com/google/play/billing/test
