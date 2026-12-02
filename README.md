# APK Builder

تطبيق Android مستقل لرفع مشروع Android بصيغة ZIP إلى مستودع GitHub عام وتشغيل GitHub Actions تلقائياً لبناء Debug وRelease.

## المتطلبات
- Android 8.0 أو أحدث.
- حساب GitHub.
- OAuth App على GitHub مع تفعيل **Enable Device Flow**.
- ضع Client ID الخاص بـ OAuth App داخل التطبيق من شاشة الإعدادات.

## ملاحظات مهمة
- المستودعات التي ينشئها التطبيق عامة، وبالتالي يصبح كود المشروع المرفوع مرئياً للجميع.
- لا يطلب التطبيق كلمة مرور GitHub ولا يضمّن رمز وصول ثابتاً. يتم تسجيل الدخول عبر Device Flow وتخزين الرمز في Android Keystore عبر EncryptedSharedPreferences.
- يتطلب رفع ملف GitHub Actions صلاحية OAuth scope باسم `workflow` بالإضافة إلى `repo`.
- يبني GitHub Actions نسختي Debug وRelease غير الموقعة. توقيع Release بمفتاحك الخاص خطوة منفصلة وآمنة.
- حد MVP الحالي: ZIP حتى 40MB، وبحد أقصى 150 ملفاً نصياً/ثنائياً ضمن Git Data API. تجاهل الملفات الأكبر من 90MB.

## البناء
يتوفر workflow في `.github/workflows/build.yml` لبناء التطبيق نفسه ونشر APK كـ Actions Artifacts.


Login crash fix: corrected the verification button attachment and improved OAuth HTTP error handling.

ZIP uploader now supports up to 2,000 project files and skips generated build/cache folders.

The app now has a refreshed dark interface, no manual Client ID field, and automatic polling after GitHub device authorization.
