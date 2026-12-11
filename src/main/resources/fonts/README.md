# Bundled editorial fonts

Place the Open Font License font files referenced by `src/main/resources/ui/theme.css` in this directory:

- `Fraunces-Regular.otf` / `Fraunces-Bold.otf` — editorial titles and masthead
- `PlusJakartaSans-Regular.ttf` / `PlusJakartaSans-Bold.ttf` — UI controls and body
- `JetBrainsMono-Regular.ttf` / `JetBrainsMono-Bold.ttf` — tabular numbers, coordinates, timestamps, R²/RMSE values

Suggested sources (Google Fonts / Open Font License):
- https://fonts.google.com/specimen/Fraunces
- https://fonts.google.com/specimen/Plus+Jakarta+Sans
- https://fonts.google.com/specimen/JetBrains+Mono

If a file is absent, JavaFX falls back to the next family in each CSS stack; layouts and behaviour are not broken.
