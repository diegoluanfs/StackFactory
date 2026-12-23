# Stack Factory — store candidate artwork and copy

Drafts for the owner-confirmed adolescent/adult positioning (not an approval claim).

- App icon for Play Console: `app/src/main/ic_launcher-playstore.png` (512×512).
- Feature graphics: `pt-BR/feature-graphic.png` and `en-US/feature-graphic.png` (1024×500 RGB PNG).
- Localized suggested descriptions: the respective `listing.md` files.
- Artwork depicts the brand's stack/timing mechanic; it is not a gameplay screenshot. Capture and upload actual candidate screenshots of menu, play, skill selection and results, with no personal data. Any additional features shown must actually be reachable by normal users.
- Review ALL active listings (default and Bronze custom listing) and every locale. This package supplies only pt-BR and en-US. Do not publish unreviewed translations, reuse obsolete visuals, or change the declared audience solely to avoid a policy review.
- Preserve actual title/package/user inventory. No ratings, promotional prices, misleading offers, paid-currency claims or claims of zero data collection.
- The candidate enables adult-only contextual AdMob subject to UMP, and Analytics/Crashlytics subject to adult opt-in. Paid operations remain pending commerce acceptance. Play Games and referral requests have adult-only application guards. Necessary account and game data are separate; verify actual runtime behavior and all active versions before changing Play declarations.
- Do not upload an AAB until the acceptance gates in AUDIENCE-ACCEPTANCE.md and COMPLIANCE-1.9.1.md are resolved.

## Real screenshots (Windows)
After installing the candidate on a dedicated test emulator, execute:
```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File .\tools\qualitylab\CAPTURAR-LOJA.ps1 -Serial emulator-5554
```
The script verifies package version and captures the visible app without generating or retouching images. Navigate manually between prompts. Debug captures are suitable for internal review only; repeat with a matching signed release build on a 9:16 emulator (e.g. 1080x1920) before publishing. Check the current Play asset specifications, including opaque 24-bit PNG or JPEG. This runner preserves the native capture and does not certify image encoding for upload. Use a clean test account and no private data. Review the screenshots visually and remove anything unsuitable before selecting phone screenshots for both standard and Bronze listings, for each active locale. The output stays under .qualitylab; it is never uploaded automatically.
