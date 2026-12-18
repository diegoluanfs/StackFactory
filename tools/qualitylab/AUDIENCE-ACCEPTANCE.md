# Audience acceptance — publication blocker

The Play Console rejection concerns the actual target audience, not only marketing descriptions or IARC ratings. Do not mark the gate passed from static checks, an age gate, changing colors, or disabling ads alone.

## Owner's intended audience (2026-12-18)
- Decision supplied by the owner: adolescents and adults (the existing 13–15, 16–17 and 18+ age groups, subject to actual evidence and applicable locale-specific requirements). This does not establish that the actual app is not child-directed. The Play rejection explicitly identifies child appeal in both the application and the store listing.
- Actual product positioning: precision timing, overlap-based stacking, precision XP and strategic skill choices. The original gameplay, score, rendering, inventories and global cosmetics remain available. No cosmetic entitlements removed. New optional technique guide explains the real rules. No superficial age gate, reviewer mode, or age-data collection.
- Replaced launch artwork and icon with an industrial steel stack mark; the existing industrial in-game background is preserved. Store feature graphics and truthful draft copy for pt-BR and en-US are in `tools/qualitylab/store`; replace actual store assets for every active language and custom listing only after checking them against captured gameplay. The feature graphic is brand artwork, not an actual gameplay screenshot. Upload real screenshots of the candidate, not generated mockups.
- Privacy minimization for all accounts, ages, devices and reviewers: ads, paid commerce and optional telemetry remain held; AD_ID permission is explicitly removed at manifest merge; Analytics has hard deactivation metadata. New telemetry opt-in requests are rejected while held; old consent is not reused and can be revoked. This does not establish zero SDK startup traffic or full account deletion. Verify merged manifest, upgraded installations, Firebase/Crashlytics/Play Games/service behavior and actual network traffic. Do not resume collection or commerce until age-appropriate safeguards and backend acceptance are verified.
- Google notes that adolescents may count as children depending on jurisdiction. Verify applicable regional obligations and actual audience; if product or listing is in fact directed to children or mixed, revise the declaration and implement Families requirements. Do not use design changes to evade that obligation.

## Evidence required (no personal data)
- Current rejection notice and exact affected release.
- Current store listing icon, feature graphic and phone screenshots in all languages, both standard and Bronze custom page.
- Actual app screens: opening splash, login, home, avatar studio and avatar catalog, daily rewards, gameplay, game over, inventory and account menu. Record short gameplay on a disposable device. No email, UID, purchase token or other personal data.
- Actual ad formats and in-game purchase availability across active versions, SDK manifest and network behavior.
- Document intended audience and compare design, text, characters, incentives, gameplay and marketing with actual audience. Record decision and justification, not a predetermined age classification.

## Decision
- If genuinely directed to children or mixed, update age declarations to actual audience and complete applicable Families requirements before release (including appropriate child/unknown-age data and ad handling). Review relevant jurisdictional obligations.
- If genuinely designed for adolescents/adults, substantiate this with actual product design and listing; address the reviewer's specific findings. Do not falsely declare an audience or remove features only for reviewers.
- Do not claim a rating or label establishes target audience. No guarantee of Google approval.

Gate status: OPEN until the actual visual and operational evidence is reviewed.
