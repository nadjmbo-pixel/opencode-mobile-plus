# OpenCode Mobile Plus — README خاص

> مرجع مستقل ومكتوب ليُقرأ كنص واحد من أي محادثة أو مساعد (مثل ChatGPT): يشرح ما أُضيف فوق تطبيق OpenCode Mobile الأصلي، وكيف تُشغَّل كل ميزة، وما حدودها بصراحة.

- **الفرع:** [`dev/plus-v1`](https://github.com/nadjmbo-pixel/opencode-mobile-plus/tree/dev/plus-v1)
- **رابط الـ APK (تحميل مباشر):** [androidApp-preview-debug.apk](https://github.com/nadjmbo-pixel/opencode-mobile-plus/releases/download/plus-v1-debug/androidApp-preview-debug.apk)
- **صفحة الإصدار:** [plus-v1-debug](https://github.com/nadjmbo-pixel/opencode-mobile-plus/releases/tag/plus-v1-debug)
- **آخر تشغيل CI ناجح:** [Actions run 50764867354](https://github.com/nadjmbo-pixel/opencode-mobile-plus/actions/runs/50764867354)
- **نسخة RAW لهذا الملف (للقراءة من شات/ChatGPT):** `https://raw.githubusercontent.com/nadjmbo-pixel/opencode-mobile-plus/dev/plus-v1/README_PLUS.md`

---

## 1) ما هو؟

**OpenCode Mobile Plus** هو نسخة مطوَّرة من OpenCode Mobile (الكود الأصلي موجود في `native/`) أُضيفت إليها أنظمة شبكة ونماذج حقيقية، دون حذف أي ميزة أصلية:

| الميزة | الحالة | أين تعمل |
|---|---|---|
| VPN حقيقي بـ WireGuard | منفَّذ عبر `VpnService` الحقيقي في أندرويد | على مستوى الجهاز كله |
| نظام بروكسي (HTTP/HTTPS CONNECT + SOCKS5) | منفَّذ مع مصادقة وفحص صحة وتبديل تلقائي | داخل طلبات التطبيق (`hardenedBaseClient`) |
| مراقب Auto IP | منفَّذ بفحص فعلي لخدمات IP العامة | داخل شاشة Plus (تبويب Auto IP) |
| مدير نماذج ذكي | منفَّذ مع ترتيب رجوع (fallback) وتهدئة بعد الفشل | داخل شاشة Plus + `ModelFallback` |
| شاشة إعدادات Plus | أربعة تبويبات: VPN / Proxy / Auto IP / Models | `PlusSettingsActivity` |

الواجهة الرسومية للشاشة الجديدة أصلية (Android Views برمجية) وبنفس ألوان التطبيق، ولا تغيّر شاشات الإعدادات الأصلية.

---

## 2) التثبيت وأول تشغيل

1. نزّل الملف: [androidApp-preview-debug.apk](https://github.com/nadjmbo-pixel/opencode-mobile-plus/releases/download/plus-v1-debug/androidApp-preview-debug.apk) (الحجم ~123 MB، نسخة debug للمعاينة).
2. افتح الملف على الهاتف واسمح بـ«تثبيت تطبيقات من مصادر غير معروفة» إن طلب أندرويد ذلك.
3. الحزمة هي `io.github.eslamasabry.opencode_mobile.native` (نسخة preview)، لذلك يمكن أن تُثبَّت بجانب النسخة العادية.
4. عند أول تشغيل، استخدم التطبيق عاديًا كما في OpenCode Mobile الأصلي (كل الميزات الأصلية باقية: المحادثات، الطرفية، المشاريع، إلخ).

### كيف تفتح شاشة Plus؟

**اضغط مطولًا على أيقونة التطبيق في الشاشة الرئيسية ← اختر «Network & Models»** من الاختصارات المنبثقة.

هذا الاختصار مُسجَّل في `shortcuts.xml` لنكهات main وpreview وdev، ويفتح `PlusSettingsActivity` مباشرة.

---

## 3) تبويب VPN (WireGuard حقيقي)

**المسار:** شاشة Plus ← تبويب **VPN**.

### كيف تشغّله؟
1. ألصق إعدادات WireGuard كاملة (من مزوّدك: Mullvad, ProtonVPN, WireGuard self-hosted...) في خانة **WireGuard configuration**، وتحتوي على قسمي `[Interface]` و`[Peer]`.
2. اكتب اسمًا للنفق في **Tunnel name** (الافتراضي `plus-vpn`). الأسماء المقبولة: 1–15 حرفًا من `a-zA-Z0-9_=+.-` فقط.
3. اضغط **Start VPN**:
   - إن كان التطبيق يطلب إذن VPN لأول مرة، ستظهر نافذة أندرويد الرسمية «طلب الاتصال بالشبكة» ← اضغط **موافق**.
   - بعد الموافقة يبدأ النفق الحقيقي، ويظهر في الأعلى: `Connected · <اسم النفق>` مع `RX`/`TX` بالبايت.
4. **Stop VPN** يوقف النفق.
5. **Save configuration** يحفظ الإعدادات مشفّرة بمفتاح **AES-GCM** داخل **Android Keystore** (لا يُحفظ المفتاح نفسه على القرص). عند إعادة الفتح تُملأ الخانات تلقائيًا.
6. **Refresh status** يحدّث حالة الاتصال.

### كيف يعمل تقنيًا؟
- التطبيق يستخدم مكتبة WireGuard الرسمية `com.wireguard.android:tunnel` (محرك userspace `GoBackend`)، وليس محاكاة أو واجهة فقط.
- خدمة `GoBackend$VpnService` تأتي من داخل مكتبة AAR المدمجة في APK، وتعمل كـ `VpnService` حقيقي في أندرويد.
- كل البيانات تمر عبر النفق على مستوى النظام (بقية التطبيقات على الهاتف تستفيد منه أيضًا).

---

## 4) تبويب Proxy (وسيط HTTP/SOCKS5 مع فحص وتبديل تلقائي)

**المسار:** شاشة Plus ← تبويب **Proxy**.

### كيف تشغّله؟
1. في خانة الإدخال أضف وسيطًا بأحد الأشكال:
   - `socks5://user:pass@host:1080`
   - `http://user:pass@host:3128`
   - `https://user:pass@host:8443` (يُعامل كوسيط HTTP مع CONNECT)
   - `host:3128` (يُفترض HTTP)
2. اضغط **Add** لإضافته إلى القائمة.
3. لكل وسيط في القائمة أزرار:
   - **Probe**: يفحص الوسيط فعليًا: اتصال TCP + مصافحة بروكسي حقيقية (طلب `CONNECT` لـ HTTP، أو مصافحة SOCKS5 مع المصادقة إن وُجدت). تظهر النتيجة `Healthy · NN ms` أو `Failed · السبب`.
   - **Use**: يختار هذا الوسيط حصريًا (يبقى مختارًا حتى لو فشل).
   - **Delete**: يحذفه، وإن كان هو النشط يعود الوضع إلى Direct.
4. **Probe all** يفحص كل الوسطاء دفعة واحدة ويعرض عدد الناجحين والفاشلين.
5. أوضاع التوجيه أعلى التبويب:
   - **Direct**: بلا وسيط.
   - **Auto failover**: يستخدم أول وسيط سليم، ثم أي وسيط لم يُفحص بعد، ولا يرجع إلى اتصال مباشر إلا إذا فشلت كل الوسطاء المعروفة. التبديل يتم تلقائيًا عند فشل الاتصال الحالي.
   - **Use** (اختيار يدوي) كما ذُكر.

### أين يُطبَّق الوسيط؟
- داخل `hardenedBaseClient` في `:core:net`: كل عميل OkHttp جديد يقرأ `ProxyRouter.activeEndpoint()` عند إنشائه، فيمرّر الطلبات عبر الوسيط المختار/التلقائي مع مصادقة OkHttp المدمجة.
- التغيير يسري على الاتصالات **الجديدة** بعد اختيار الوسيط، وليس على اتصال جارٍ بالفعل.

### حدود معروفة
- **HTTPS عبر وسيط HTTPS (TLS-to-proxy) غير مدعوم** بواسطة OkHttp؛ المدعوم هو HTTP CONNECT العادي (سواء كان الوسيط `http://` أو `https://`).
- الوسيط يخصّ اتصالات التطبيق نفسها (OkHttp)، وليس VPN على مستوى النظام.

---

## 5) تبويب Auto IP (مراقب عنوان IP العام)

**المسار:** شاشة Plus ← تبويب **Auto IP**.

### كيف تشغّله؟
1. فعّل مفتاح **Monitor while this screen is open**.
2. أدخل الفترة بالثواني بين 15 و3600 (الافتراضي 60)، ثم اضغط **Save settings**.
3. اضغط **Check now** لفحص فوري.

### ماذا يعرض؟
- عنوان IP العام الحالي، البلد/رمز الدولة إن توفّر، اسم الخدمة التي أجابت، ووقت الفحص.
- عند تغيّر العنوان: `Changed from <العنوان السابق>`، وعند ثباته: `Same address as before`.
- إذا فشلت كل الخدمات: `Could not reach any public-IP service (N attempts)`.

### كيف يعمل؟
- يجرّب خدمات IP العامة بالترتيب: `ipify` ثم `ipinfo` ثم `ifconfig.co` عبر اتصال OkHttp يمر في نفس مسار الشبكة/الوسيط النشط.
- المراقبة الدورية تعمل **فقط أثناء فتح تبويب Auto IP** (لا تعمل في الخلفية عندما تكون الشاشة مغلقة) — هذا حدّ مقصود وموضّح في الواجهة.
- الإعدادات (التفعيل والفترة) محفوظة في SharedPreferences خاصة بالتطبيق.

---

## 6) تبويب Models (مدير النماذج وترتيب الرجوع)

**المسار:** شاشة Plus ← تبويب **Models**.

### كيف تشغّله؟
1. أدخل **provider id** (مثل `anthropic`) و**model id** (مثل `claude-sonnet-4`)، ثم اضغط **Add to priority**.
2. لكل قاعدة في القائمة:
   - مفتاح تشغيل/تعطيل.
   - **Up / Down** لتغيير ترتيب الأولوية.
   - **Remove** للحذف.
   - سطر معلومات: `Enabled/Disabled · failures: N · cooling down` عند الاقتران.
3. **Clear failures** يصفّر عدّادات الفشل ومهلات التهدئة.

### ماذا يغيّر في سلوك التطبيق؟
- `ModelFallback.pick` يقرأ `ModelPriority` المشتركة في `:core:model`:
  1. يجرّب النماذج بحسب ترتيب القواعد المُفعَّلة.
  2. يتخطى النماذج المعطّلة أو التي هي في فترة تهدئة (cooling down) بعد فشل متكرر.
  3. ثم يجرّب نماذج نفس المزوّد.
  4. ثم ينتقل إلى مزوّدين آخرين **فقط** إذا كانوا مذكورين في قائمة الأولوية.
- إن كانت القائمة فارغة، يبقى سلوك الرجوع المدمج في التطبيق كما هو.
- تُحفظ القواعد في SharedPreferences عبر `ModelPriorityStore` وتُحمَّل عند الإقلاع.

### حدود معروفة
- **لا يستطيع التطبيق رفع حصص/حدود مزوّدي النماذج الخارجيين** (quota/rate limits)؛ المدير يدير اختيار النموذج وترتيبه والتبديل عند الفشل فقط.

---

## 7) البناء من المصدر والاختبارات

المستودع مبني بـ Kotlin Multiplatform + Gradle، والمصدر في `native/`:

```bash
cd native
./gradlew :androidApp:assemblePreviewDebug        # بناء APK نكهة المعاينة (يحتاج JDK 17 + Android SDK 37)
./gradlew :core:net:desktopTest --tests "io.github.eslamasabry.oc.core.net.proxy.*"
./gradlew :core:model:desktopTest --tests "io.github.eslamasabry.oc.core.model.ModelPriorityTest"
./gradlew :feature:chat:desktopTest --tests "io.github.eslamasabry.oc.feature.chat.ModelPriorityFallbackTest"
./gradlew :androidApp:testPreviewDebugUnitTest \
  --tests "io.github.eslamasabry.opencode_mobile.release.AppEntryContractTest" \
  --tests "io.github.eslamasabry.opencode_mobile.release.ManifestHardeningTest"
```

> ملاحظة ذاكرة: على GitHub Actions استخدم `-Dorg.gradle.jvmargs="-Xmx6g -XX:MaxMetaspaceSize=1536m ..."`؛ القيمة الافتراضية 2 GB في `gradle.properties` المضبوطة للهاتف تسبب `OutOfMemoryError` في R8/D8 عند بناء APK كامل.

سير العمل `.github/workflows/build-apk.yml` يقوم تلقائيًا عند الدفع إلى `dev/plus-v1` بـ:
1. جلب الاعتماديات الموثقة (`./tools/vendor/fetch.sh`).
2. بناء `:androidApp:assemblePreviewDebug`.
3. تشغيل اختبارات الوسيط وAuto IP (`:core:net:desktopTest`).
4. تشغيل اختبار `ModelPriorityTest`.
5. تشغيل اختبار `ModelPriorityFallbackTest`.
6. تشغيل اختبارَي العقد `AppEntryContractTest` و`ManifestHardeningTest`.
7. رفع الـ APK كـ artifact.

**نتيجة آخر تشغيل:** كل الخطوات ناجحة (5 خطوات بناء/اختبار خضراء).

---

## 8) ما لم يُتحقَّق منه (بصراحة)

- **لم يُشغَّل التطبيق على هاتف أندرويد حقيقي** أثناء التطوير (البيئة لا تحتوي جهازًا ولا محاكيًا)؛ لذلك لم يُختبر اتصال VPN فعلي ولا بروكسي فعلي على شبكة حقيقية. كل ما ورد أعلاه مبني من كود حقيقي واختبارات وحدة/عقود ناجحة.
- TLS-to-proxy (وسيط HTTPS مع TLS) غير مدعوم كما ذُكر.
- Auto IP يراقب فقط أثناء فتح التبويب.
- إدارة حصص المزوّدين الخارجيين غير ممكنة من التطبيق.

---

## 9) خريطة الملفات المضافة/المعدَّلة

| الملف | الدور |
|---|---|
| `native/core/net/src/commonMain/.../proxy/ProxyEndpoint.kt` | تحليل صيغ الوسيط |
| `native/core/net/src/commonMain/.../proxy/ProxyRoute.kt` | حالة القائمة والصحة والتوجيه والتبديل التلقائي |
| `native/core/net/src/commonMain/.../proxy/ProxyProbe.kt` | واجهة الفحص |
| `native/core/net/src/commonMain/.../proxy/PublicIp.kt` | مراقب IP العام |
| `native/core/net/src/jvmShared/.../proxy/JvmProxyProber.kt` | فحص حقيقي عبر TCP/HTTP CONNECT/SOCKS5 + جلب IP |
| `native/core/net/src/jvmShared/.../okhttp/OkHttpEngineFactory.kt` | تمرير طلبات التطبيق عبر الوسيط النشط |
| `native/core/model/src/commonMain/.../ModelPriority.kt` | حالة ترتيب النماذج والفشل والتهدئة |
| `native/feature/chat/src/commonMain/.../ModelFallback.kt` | استخدام ترتيب المدير في الرجوع |
| `native/android/platform/src/main/.../WireGuardVpn.kt` | نفق WireGuard الحقيقي |
| `native/android/platform/src/main/.../plus/PlusStores.kt` | مخازن الوسيط والنماذج وIP وVPN (AES-GCM + Keystore) و`PlusRuntime` |
| `native/androidApp/src/main/.../PlusSettingsActivity.kt` | شاشة Plus بالتبويبات الأربعة |
| `native/androidApp/src/main/res/xml/shortcuts.xml` (+ preview/dev) | اختصار «Network & Models» |
| `native/androidApp/src/main/res/values/strings_plus.xml` | نصوص الاختصار |
| `.github/workflows/build-apk.yml` | بناء APK وتشغيل الاختبارات ورفع الـ artifact |

---

## 10) روابط سريعة

- APK: https://github.com/nadjmbo-pixel/opencode-mobile-plus/releases/download/plus-v1-debug/androidApp-preview-debug.apk
- الإصدار: https://github.com/nadjmbo-pixel/opencode-mobile-plus/releases/tag/plus-v1-debug
- الفرع: https://github.com/nadjmbo-pixel/opencode-mobile-plus/tree/dev/plus-v1
- README الأصلي للمشروع: [README.md](README.md)
