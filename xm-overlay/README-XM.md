# AERHER-XM cursor controls update
- Front-camera input is treated as a flat 2D landmark plane; no 3D hand rendering is used.
- Default X and Y cursor directions are inverted; each axis can be changed independently in app settings.
- Sensitivity is adjustable in-app and saved with SharedPreferences.
- Cursor movement alone never clicks. Only an intentional thumb-index pinch release can click; pinch-to-click can be disabled.
- Glass-style translucent panels are used for the main screen and cursor settings.
- Accessibility permission is powerful: it allows the app to inject screen gestures when the user intentionally enables it.
