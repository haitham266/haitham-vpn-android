# Haitham VPN for Android

**English** | [العربية](#haitham-vpn--android)

An Android VPN app with an Arabic interface. It loads the public VPN Gate server list from a GitHub mirror and connects through the free, open-source OpenVPN for Android engine (package `de.blinkt.openvpn`), which you install once. If a server drops, it switches automatically to the nearest one.

Public servers come from the VPN Gate project (University of Tsukuba, Japan). Haitham VPN is the interface and control layer only.

---

# Haitham VPN — Android

تطبيق أندرويد بنفس فكرة نسخة الويندوز: يسحب قائمة سيرفرات VPN Gate من GitHub،
واجهة عربية أنيقة، وإعادة اتصال تلقائي (لا يتوقف — لو انقطع سيرفر ينتقل لأقرب واحد).

## كيف يعمل؟

تطبيق Haitham VPN هو **الواجهة والتحكّم**، ويستخدم محرك **OpenVPN for Android**
(تطبيق مجاني ومفتوح المصدر) لإنشاء الاتصال الفعلي عبر واجهته الرسمية (API).
لذلك التطبيق خفيف ويُبنى بسهولة، والمستخدم يثبّت محرك OpenVPN مرة واحدة.

## خطوات البناء على GitHub (مجاناً)

1. ارفع كل ملفات هذا المجلد إلى المستودع (Add file → Upload files، اسحب كل شيء، Commit).
   - تأكد أن المجلد `.github` رُفع (قد يخفيه بعض المتصفحات لأنه يبدأ بنقطة).
2. افتح تبويب **Actions** في المستودع، ووافق على تشغيل الـ workflow إن طُلب.
3. سيبدأ البناء تلقائياً (أو شغّله يدوياً: Actions → Build Haitham VPN APK → Run workflow).
4. بعد انتهاء البناء (حوالي 3–6 دقائق):
   - من تبويب **Releases** ستجد `HaithamVPN-release` فيه ملف `app-release.apk`.
   - أو من صفحة الـ workflow، قسم **Artifacts**.
5. حمّل الـ APK على جوالك وثبّته (فعّل «تثبيت من مصادر غير معروفة» إن طُلب).

## على الجوال (مرة واحدة)

1. ثبّت محرك **OpenVPN for Android** من Google Play أو F-Droid
   (الحزمة: `de.blinkt.openvpn`). التطبيق يفتح لك صفحته تلقائياً لو لم يكن مثبتاً.
2. افتح Haitham VPN واضغط زر الاتصال. أول مرة يطلب موافقتين:
   - السماح لـ Haitham VPN باستخدام واجهة OpenVPN.
   - إذن نظام الـ VPN من أندرويد.
3. بعدها يتصل، ولو انقطع سيرفر ينتقل تلقائياً لأقرب سيرفر بلا توقف.

## مصدر السيرفرات

يُسحب ملف القائمة من مرايا GitHub (محدّثة كل ساعة)، نفس مصدر نسخة الويندوز:
`GeorgeXie2333/vpngate-list-mirror`. لتغيير المصدر عدّل `SERVERS_URL_*`
في `app/build.gradle`.

## ملاحظات

- السيرفرات العامة مقدمة من مشروع VPN Gate (جامعة تسوكوبا، اليابان).
- ملفات `de/blinkt/openvpn/api` هي واجهة OpenVPN الرسمية ومعفاة من ترخيص GPL
  (مذكور في رأس الملفات).
- يمكنك إضافة سيرفرك الخاص لاحقاً (OpenVPN على ميكروتيك/VPS) عبر استيراد ملف `.ovpn`
  في تطبيق OpenVPN for Android مباشرة.

## الترخيص

كود التطبيق بترخيص MIT (ملف LICENSE). الملفات داخل `de/blinkt/openvpn/api` هي واجهة OpenVPN الرسمية ولها ترخيصها الخاص (مذكور في رأس الملفات).
