# Firebase — مكتبة الروّاد (push notifications)

Created 2026-12-12 in Ahmed's Google account (ahmed67669595@gmail.com) via Firebase console.
Analytics disabled. MFA warning: enable 2-step verification before 17 Dec 2026 to keep Firebase access.

- Project name / ID: maktaba-alruwad
- Project number (gcmSenderId): 654581894733
- Android package: com.maktaba.app, nickname مكتبة الروّاد
- Android App ID (applicationId): 1:654581894733:android:6c50a39ddfb225a3ea1604
- apiKey (Android key, auto created by Firebase — public client identifier, ships in APK): <FIREBASE_API_KEY>
- Browser key (not used by the app): <FIREBASE_API_KEY>
- Storage bucket (default): maktaba-alruwad.firebasestorage.app
- Settings: https://console.firebase.google.com/project/maktaba-alruwad/settings/general/android:com.maktaba.app

Push architecture: student app subscribes to FCM topic «announcements»; admin send triggers
Supabase Edge Function maktaba-push, which verifies the admin code and calls FCM HTTP v1.
The FCM service-account private key lives ONLY as Supabase secret FCM_SERVICE_ACCOUNT,
pasted by Ahmed himself — never in chat, code, APK, or this file.
