بناء التطبيق على GitHub
=======================
1) أنشئ مستودعاً جديداً (يفضّل Private) وارفع كل محتويات هذا المجلد، بما فيه المجلد المخفي .github
2) أنشئ OAuth Client من نوع Android في Google Cloud:
   - Package name: com.hajal.water
   - SHA-1: 12:98:9D:49:7E:19:F2:55:54:53:50:42:33:8E:38:EC:F1:5B:F8:AD
   - فعّل Google Sheets API، وأضف حسابك في Test users على شاشة الموافقة.
3) في GitHub: تبويب Actions ثم Build APK ثم Run workflow (أو يعمل تلقائياً عند أي رفع).
4) بعد انتهاء البناء (3-6 دقائق) افتح التشغيلة ونزّل Artifact باسم Mashroo2026-apk، فك الضغط وثبّت app-debug.apk.
