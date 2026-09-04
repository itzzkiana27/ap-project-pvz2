# Phase 3 reactions upgrade

This package preserves the existing project source and the previously integrated
music/SFX, while upgrading the network match reaction interface required by
Phase 3.

## Included reactions

- Three prepared text messages: `GOOD GAME`, `WELL PLAYED`, and `WATCH OUT`.
- Three graphical emojis: happy sunflower, angry chili, and playful brain.
- Three distinct bonus animated stickers: waving sunflower, dancing zombie,
  and party brain.

## In-game behavior

- All nine reactions are selectable from the match communication panel.
- Emoji and sticker choices use authored transparent PNG artwork instead of
  Unicode characters.
- Sent reactions continue through the existing network protocol and appear in
  a framed graphical popup on the other player's screen.
- The three bonus stickers use different Scene2D animations: wave/bob,
  side-to-side dance, and party pulse/rotation.
- Reaction protocol identifiers were intentionally left unchanged, preserving
  compatibility with the existing server allow-list and clients.

## Asset location

The six authored PNG files are under:

`src/assets/ui/network/reactions/`

If a reaction PNG is missing, the existing generated fallback remains available
so a missing optional artwork file does not crash the match.

## Follow-up polish

- Normalized the world-map badge size with a fixed authored green/blue/gray
  marker underneath the naturally fitted PAM animation. This avoids both the
  tiny unlocked/boss dots and the oversized completed disk while preserving a
  subtle animated layer.
- Removed the server tick counter from the network match HUD.
- Network projectile impacts now always produce hit/defeat audio, independent
  of whether PAM effects are available.
- Network zombie placement uses three restrained Ancient Egypt groan variants;
  zombie attacks use the authentic bite sound.
- Settings and Pause sliders now display percentages, update the shared audio
  manager live, persist values, and resynchronize whenever Pause opens.
