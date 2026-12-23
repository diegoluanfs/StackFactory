# Audience acceptance — publication blocker

The Play Console rejection concerns the actual target audience, not only marketing descriptions or IARC ratings. Do not mark the gate passed from static checks, an age gate, changing colors, or disabling ads alone.

## Owner's intended audience (2026-12-18)
- Decision supplied by the owner: adolescents and adults (the existing 13–15, 16–17 and 18+ age groups, subject to actual evidence and applicable locale-specific requirements). This does not establish that the actual app is not child-directed. The Play rejection explicitly identifies child appeal in both the application and the store listing.
- Actual product positioning: precision timing, overlap-based stacking, precision XP and strategic skill choices. The original gameplay, score, rendering, inventories and global cosmetics remain available. No cosmetic entitlements removed. New optional technique guide explains the real rules. A neutral, optional age declaration is now used for optional remote services; it stores only a local band. No reviewer mode.
- Restored the original neon stacked-block launcher and opening artwork at the owner's request. The existing industrial in-game background is preserved. Reassess child appeal of this exact asset and every listing before submission. Store feature graphics and truthful draft copy for pt-BR and en-US are in `tools/qualitylab/store`; replace actual store assets for every active language and custom listing only after checking them against captured gameplay. The feature graphic is brand artwork, not an actual gameplay screenshot. Upload real screenshots of the candidate, not generated mockups.
- Privacy minimization is uniform for all accounts and reviewers. Commercial AdMob requests require adult classification, successful UMP gating and a non-personalized G-rated request configuration; Analytics/Crashlytics require a new opt-in and adult classification. Advertising identifiers and AdServices permissions are removed. Paid commerce remains subject to backend acceptance. Verify actual merged artifacts, SDK startup traffic, upgrades, user consent and account deletion; no assertion of zero collection.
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


## 1.9.5 — configuração atual (evolução desde 1.9.1)
A versão candidata agora habilita AdMob não personalizado e Analytics/Crashlytics mediante condições de idade adulta e consentimento. Menores e idade desconhecida continuam sem coleta/ads opcionais. Confirme no dispositivo e nos consoles antes de afirmar conformidade. Consulte INTEGRATION-TESTING.md; a declaração de público e a revisão da apresentação continuam necessárias.

### Revalidação 1.9.5
- Testar quatro estados: não informado, criança, adolescente, adulto; verificar a ausência de requests opcionais de Play Games e indicação nos três primeiros, inclusive após troca de conta e revisão da idade. Testar também as operações necessárias de conta e exclusão.
- Medir inicialização automática de SDKs e tráfego real (inclusive upgrade). A restrição é aplicada às chamadas do app, não certifica SDKs nem cancela chamadas já em voo. Avaliar separadamente o acesso/consentimento de menores para autenticação, armazenamento de progresso e serviços de conta; esta versão não bloqueia esses fluxos apenas por idade.
- Capturar app real e revisar toda apresentação, incluindo catálogo, recompensas e páginas padrão e Bronze. Adolescentes e adultos continuam sendo o público pretendido; declarar somente idades realmente atendidas.
