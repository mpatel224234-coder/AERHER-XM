# AERHER-XM cursor controls update

## Hand tracking engine
- Uses the dedicated MediaPipe Hand Landmarker task directly instead of Gesture Recognizer.
- Reads all 21 normalized hand landmarks; finger gestures are derived from finger-joint positions.
- CameraX frames are rotated upright using ImageProxy rotation metadata before inference.
- Runs in LIVE_STREAM mode with one-hand tracking and tuned confidence thresholds.
- The model is downloaded during the GitHub Actions build into app assets.

## Cursor controls
- Sensitivity is adjustable in-app and saved with SharedPreferences.
- Cursor movement alone never clicks. Only an intentional thumb-index pinch release can click; pinch-to-click can be disabled.
- Two-finger scrolling and open-palm navigation are supported.
- Glass-style translucent panels are used for the main screen and cursor settings.

## Important
Direct Hand Landmarker gives the app direct access to the 21 finger landmarks; it is not a completely unrelated third-party model. Lighting, camera focus, hand distance, motion blur, and device performance still affect accuracy. The APK must be built and tested on a physical phone before claiming accuracy improvements.
