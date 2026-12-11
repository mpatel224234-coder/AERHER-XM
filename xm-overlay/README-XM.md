# AERHER-XM Air Cursor controls (v0.4)
- Index-point gesture (Pointing_Up): move the index fingertip to control the smoothed cursor; moving the finger up/down triggers a throttled page scroll.
- Thumb + index pinch: one click per pinch. The fingers must separate before another click is armed.
- Open palm (Open_Palm): horizontal palm movement triggers a left/right swipe.
- Cursor uses exponential smoothing to reduce landmark jitter.
- Tracking runs through a visible foreground camera service. Accessibility actions require the user to enable the service in Android settings.
- Model inference is on-device; camera frames are not uploaded by this app.
