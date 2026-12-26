# CimaHub 3.2 — تطبيق أندرويد للأفلام والمسلسلات (مستقل بالكامل · متعدد المصادر · مشغّل احترافي)

APK واحد يعمل مباشرة على أندرويد **بدون بايثون وبدون سيرفر**: كل منطق الموقع
(التصنيفات، البحث، المسلسلات والحلقات، استخراج السيرفرات) منقول إلى Java داخل التطبيق،
والواجهة HTML عربية تعمل في WebView على واجهة محلية وهمية `http://app.cimahub/`
يتم اعتراض طلباتها عبر `shouldInterceptRequest`.

## الملف الجاهز
- `/workspace/cimahub.apk` (~180 KB) — نسخة `3.2` (`versionCode 7`) موقّعة v2+v3
- البناء في: `/workspace/cimahub/out/cimahub.apk`

| البند | القيمة |
|---|---|
| Package | `com.mh.cimahub` |
| Label | CimaHub |
| minSdk / targetSdk | 24 / 34 (أندرويد 7 → 15+) |
| الأذونات | INTERNET، ACCESS_NETWORK_STATE |
| التوقيع | RSA-2048، SHA-256: `f41caf03…348c` |

## أوضاع التشغيل (زر ⚙)
1. **الوضع المدمج (الافتراضي):** لا يحتاج أي سيرفر. التطبيق يتصل مباشرة
   بـ `shoffree.cc` من كود Java داخلي:
   - `GET /api/categories` · `GET /api/list` · `GET /api/search`
   - `GET /api/series` (المواسم والحلقات)
   - `GET /api/resolve` (POST إلى `/streem/sources/...` بمفتاح `STREEM_KEY`)
   - `GET /proxy?url=…&ref=…` (تمرير الفيديو مع Referer + دعم Range + إعادة كتابة m3u8)
   - إن رد الموقع بتحدي Cloudflare (403/503) يتم الجلب تلقائيًا عبر WebView مخفي
     يجتاز التحدي ثم `fetch()` بنفس الجلسة مع Referer، وتُقرأ الاستجابة على دفعات
     60KB (حتى لا تُقتطع الاستجابات الكبيرة)، والنتيجة تُعاد لنفس الـ API.
2. **سيرفر خارجي:** تشغيل `shoffree_web.py` (8088) أو `cimawbas_red.py` (8080)
   على نفس الجهاز ثم اختيار الرابط من الإعدادات — نفس منطق النسخة السابقة.

## المصادر المدعومة (منتقي «المصدر» أعلى القائمة، يُحفظ محليًا)
| المصدر | التصنيفات | القائمة/البحث | المسلسلات | استخراج التشغيل |
|---|---|---|---|---|
| Shoflive (الأساسي) | ✓ | ✓ | ✓ | streem servers عبر WebView عند الحاجة |
| WeCima (`wecima.bar` API) | ✓ | ✓ | ✓ (مواسم/حلقات عبر `season_slug`) | `action=stream` → m3u8 + روابط تحميل إن وُجدت |
| AloyTV (`wp-json/wp/v2`) | ✓ | ✓ | — (حلقات منفردة) | صفحة `/watch/{slug}/servers/` + فك ok.ru (`data-options`) |
| ShooFlive (`wp-json/wp/v2`) | ✓ | ✓ | (تاب مسلسلات = episodes) | iframe `shooof.online/play/…` ثم سيرفرات `?serv=N` → jwplayer m3u8/mp4 |
| Akwam (`akwams.one`) | أقسام | ✓ | ✓ | `…/watch`: ok.ru/osm + mxdrop (fك packer) + محاولة التقاط وسائط WebView لبقية السيرفرات (mxdrop/hgcloud/voe/vk/filemoon...) |

المصادر المؤجّلة (السكربتات مرفقة في `.andcode-attachments`): CimaWbas، MySeed (قالب الموقع تغيّر)، AnimeSlayer (CF + نموذج مختلف)، AnimeTom API (521)، SnapFree/SuperSnap (بنية IPTV/AES مختلفة).

## المزايا
- تصنيفات (أفلام/مسلسلات) + بحث + ترقيم صفحات.
- بطاقات بعناوين وصور (الصور تُمرَّر عبر البروكسي لتجاوز Referer/الحجب).
- مسلسلات: اختيار الموسم + قائمة الحلقات (مع أزرار رجوع تعمل مع `history.pushState`).
- **مشغّل احترافي مخصّص:** شريط تقدم مع المخزّن المؤقت + الوقت الحالي/الكلي، إيقاف/تشغيل،
  تأخير/تقديم 10 ثوانٍ (أزرار + نقر مزدوج يمين/يسار الشاشة)، كتم الصوت، سرعات ×0.5→×2،
  ملء الشاشة، مؤشر انتظار، إخفاء تلقائي للتحكم، اختيار السيرفر وجودات HLS (تلقائي/1080p/720p...)،
  وشارة **«الجودة»** تظهر تحت/بجانب اسم العنوان وتُحدَّث بالجودة الفعلية (ارتفاع مستوى HLS أو ارتفاع الفيديو الأصلي).
- زر **رابط مباشر**: الصق أي m3u8/mp4 ويعمل تشغيله فورًا (حتى لو الموقع حجب).
- ملء الشاشة عبر `onShowCustomView`، تحميل عبر DownloadManager، رفع ملفات، قبول cookies.
- شاشة خطأ عربية مع إعادة المحاولة والإعدادات.
- TLS: يرفض شهادات SSL غير الموثوقة إلا لـ localhost.

## هيكل المشروع
```
cimahub/
├── app/src/main/java/com/mh/cimahub/MainActivity.java   # الواجهة، WebView، الإعدادات
├── app/src/main/java/com/mh/cimahub/Engine.java         # محرك الجلب/التحليل/البروكسي
├── app/src/main/assets/index.html                       # واجهة التطبيق
├── app/src/main/assets/hls.min.js                       # hls.js مدمج
├── tools/build_apk.py  # AXML يدوي + javac + d8 + zip + apksigner
├── build.sh
├── keystore/cimahub.jks  # alias=cimahub, store/key pass=cimahub123
└── out/
```

## البناء
```sh
sh build.sh /tmp/opencode/sdk     # ينتهي إلى /workspace/cimahub.apk
```
يتطلب `openjdk17-jdk` + `android.jar` (API 34) + `d8.jar` + `apksigner.jar` فقط
(بدون aapt2 ولا Gradle).

## حالة التحقق
- `javac` + `d8` ✓ (MainActivity + Engine + 17 كلاس، classes.dex = 46 KB).
- `apksigner verify` ✓ v2/v3؛ قراءة Manifest مستقلة ✓ (package/label/version/manifest).
- 37 اختبار وحدة على محرك Java (بيانات HTML/JSON تجريبية): التصنيفات، البطاقات،
  المواسم/الحلقات، استخراج السيرفرات وترتيب الجودات، إعادة كتابة m3u8، فك الكيانات ✓.
- اختبار محاكي لواجهة JS في QuickJS: التصفح، البحث، فيلم، مسلسل، حلقة، خطأ السيرفر ✓.
- الموقع الحقيقي `shoffree.cc` يرد حاليًا 403 (Cloudflare) على الطلبات الخام من بيئة
  الاختبار؛ مسار WebView المخفي هو البديل، ولم يُختبر على جهاز فعلي.
- التثبيت على الجهاز لم يُنفَّذ (اتصال تحكم الجهاز مغلق) — ثبّت الملف يدويًا.
