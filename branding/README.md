# Ortol branding

| File | Use |
|---|---|
| `ortol-icon.png` | **Primary app icon** (chrome double-O). Source for every generated icon. |
| `ortol-icon-backup-ripple.png` | Backup icon (ripple pool). Not used by the build. |
| `ortol-flat.svg` | Flat single-colour glyph (two linked rings), generated. |

To change the icon, replace `ortol-icon.png` (1024×1024, transparent rounded corners) and run:

```sh
python3 scripts/gen_brand_assets.py
```

This regenerates the Android launcher, splash, themed and status-bar icons, the in-app logo, and the
desktop `logo.png` / `.ico` / `.icns` / `.svg`. If the new artwork has a different backdrop colour, update
`ICON_BACKGROUND` in the script and `ortol_icon_background` in `androidApp/src/main/res/values/colors.xml`.
