# ادامهٔ کار روی MoPhone

**نتیجهٔ تست روی گوشی** — طبق گزارش کاربر، در نسخهٔ ۰٫۲٫۲ ورود به Settings → Permissions دیگر باعث کرش نمی‌شود. در نسخهٔ ۰٫۲٫۱ اپ در همین مرحله بسته می‌شد. قدم بعدی بررسی وضعیت دسترسی مخاطبین است.

برای نصب مجدد، [IPA نسخهٔ ۰٫۲٫۲، بیلد ۴](https://github.com/Mortedza/MoPhone/releases/download/v0.2.2/MoPhone-0.2.2-4-unsigned.ipa) را با myud امضا و نصب کن.

برای اندروید همان [Sender نسخهٔ ۰٫۲٫۰، فقط ARM64](https://github.com/Mortedza/MoPhone/releases/download/v0.2.0/MoPhone-Sender-0.2.0-arm64.apk) را نگه دار. وصله‌های بعدی فقط برای آیفون بودند. هش فایل‌ها در [ریلیز آیفون](https://github.com/Mortedza/MoPhone/releases/tag/v0.2.2) و [ریلیز اندروید](https://github.com/Mortedza/MoPhone/releases/tag/v0.2.0) قرار دارد.

## شروع روی سیستم محل کار

اگر پروژه را روی این سیستم نداری، دستورهای زیر را اجرا کن.

```sh
git clone https://github.com/Mortedza/MoPhone.git
cd MoPhone
git status -sb
```

اگر قبلاً کلون کرده‌ای، در پوشهٔ پروژه ابتدا `git status -sb` را ببین. اگر تغییر محلی نداری، با `git switch main` و سپس `git pull --ff-only origin main` به‌روز شو. توسعه روی `main` انجام می‌شود. سورس IPA منتشرشده تگ `v0.2.2` و کامیت `e03a425` است. تغییرات بعدی تا زمان نوشتن این فایل مربوط به انتشار و صف رانر بوده‌اند.

## چه کارهایی انجام شد

| نسخه | تغییرات و نتیجه |
| --- | --- |
| ۰٫۱٫۰ | پروژه از [EZcall](https://github.com/ehsatn/EZcall) به MoPhone منتقل شد. آیفون گیرنده و اندروید فرستنده است. اتصال محلی بلوتوث است. اپ جدا نصب می‌شود. نوار وضعیت مخفی شد و Dynamic Island باقی ماند. انتخابگر سیم‌کارت شماره‌گیر و پیامک حذف شد و سیم پیش‌فرض اندروید استفاده می‌شود. رنگ آواتارها و نمایش دو آنتن هم تغییر کرد. |
| ۰٫۲٫۰ | [لوگوی سبز تلفن و پیام](docs/brand/MoPhoneIcon-v0.2.png) به آیکن، رابط کاربری و اعلان‌ها اضافه شد. نوع شبکه مثل 4G کنار آنتن هر سیم‌کارت، در صورت گزارش اندروید، نمایش داده می‌شود. نمایش وضعیت مجوز مخاطبین تغییر کرد. روی آیفون با زدن چرخ‌دنده کرش گزارش شد. |
| ۰٫۲٫۱ | خواندن وضعیت Contacts و Siri به ورود به Permissions منتقل شد. کاربر خروجی Actions را تست کرد. Settings باز شد ولی Permissions کرش کرد. این نسخه ریلیز عمومی نشد. |
| ۰٫۲٫۲ | بررسی خودکار Siri و AutoFill از صفحهٔ Permissions حذف شد. وضعیت Contacts هنگام ورود، بعد از درخواست مجوز و هنگام برگشت به اپ خوانده می‌شود. [بیلد دستگاه](https://github.com/Mortedza/MoPhone/actions/runs/52382122081) و [انتشار با بررسی SHA-256](https://github.com/Mortedza/MoPhone/actions/runs/52390761544) موفق شدند. |

## مشکل باز و مسیر عیب‌یابی

**Siri Calling و SMS Code AutoFill فعلاً هر دو تنظیمات عمومی MoPhone در iOS را باز می‌کنند.** در این نسخه دکمهٔ Siri درخواست مستقیم مجوز نمی‌دهد و دکمهٔ AutoFill وضعیت فعال بودن را نشان نمی‌دهد. این راه‌حل موقت برای جلوگیری از کرش هنگام ورود به صفحه است. بدون گزارش کرش، علت قطعی و نقش امضای myud مشخص نیست.

1. برای تست مجدد در Settings → About نسخهٔ ۰٫۲٫۲ (۴) را تأیید کن. Permissions را باز کن، برگرد و دوباره وارد شو. اگر کرش دوباره رخ داد، زمان، مدل آیفون و نسخهٔ iOS را ثبت کن. در Settings → Privacy & Security → Analytics & Improvements → Analytics Data دنبال فایل همان زمان با نام MoPhone یا ezcall بگرد. قبل از اشتراک‌گذاری، اطلاعات شخصی را حذف کن.
2. دسترسی iPhone Contacts را تغییر بده و بعد از برگشت وضعیت Allowed، Limited یا Off را بررسی کن. وارد کردن مخاطبین داخل اپ با گزینهٔ جداگانهٔ Import Contacts انجام می‌شود.
3. برای فعال‌سازی واقعی Siri و AutoFill، قابلیت‌های امضای نهایی اپ و افزونه را با [مجوزهای اپ](ios/Ezcall.entitlements) و [مجوزهای افزونه](ios/EzcallAutoFill.entitlements) مقایسه کن. App Group مشترک را هم بررسی کن. هر سرویس را جداگانه تست کن. فایل‌های امضا و رمزها را در ریپو قرار نده.
4. تست `testPermissionsPageOpensWithoutSigningCapabilities` در [PairingUITests.swift](ios/ezcallUITests/PairingUITests.swift) اضافه شد. اجرای دستی در صف لغو شد و بیلد منتشرشده از نوع push بود که تست شبیه‌ساز را رد می‌کند. **تست جدید هنوز نتیجهٔ موفق ثبت‌شده ندارد.** برای اجرا از [Build MoPhone IPA](https://github.com/Mortedza/MoPhone/actions/workflows/ios-ipa.yml) گزینهٔ Run workflow روی main را بزن.

## نقشهٔ سورس و بیلد

- [EzcallApp.swift](ios/ezcall/EzcallApp.swift) شامل `RelaySettings`، `permissionSettings` و `PasscodeAutoFillPermission` است. در [RelayController.swift](ios/ezcall/RelayController.swift) تابع `refreshPasscodes()` هنوز در مسیرهای دیگری به مخزن AutoFill دسترسی دارد. اگر کرش هنگام برگشت به اپ رخ داد، این مسیر را بررسی کن.
- [SenderSim.kt](android/app/src/main/java/app/ezcall/android/SenderSim.kt) وضعیت هر سیم‌کارت را می‌فرستد. [RelayActivityAttributes.swift](ios/ezcallWidgets/RelayActivityAttributes.swift) نوع شبکه را تبدیل می‌کند و [RelayStatusBadge.swift](ios/ezcallWidgets/RelayStatusBadge.swift) آنتن‌ها را نشان می‌دهد.
- شناسهٔ آیفون `com.mortedza.mophone` و اندروید `com.mortedza.mophone.sender` است. نام داخلی پروژهٔ Xcode و scheme همچنان `ezcall` است. نام‌های داخلی را سراسری جایگزین نکن.
- برای نسخهٔ بعدی آیفون، نسخه و شمارهٔ بیلد را در [پروژهٔ Xcode](ios/ezcall.xcodeproj/project.pbxproj) و کنترل نسخه را در [ios-ipa.yml](.github/workflows/ios-ipa.yml) هماهنگ کن. رانر رایگان `xcode-27` است. [انتشار ۰٫۲٫۲](.github/workflows/publish-ios-022.yml) و [تلاش مجدد صف](.github/workflows/retry-ios-020.yml) به شناسه‌های همین اجرا وابسته‌اند. برای نسخهٔ بعد باید شناسه‌ها و مقصد انتشار را به‌روز کنی.
- [بیلد اندروید](.github/workflows/android.yml) و تست‌های Sender نسخهٔ ۰٫۲٫۰ موفق بودند. [تنظیمات Gradle](android/app/build.gradle.kts) فعلاً از کلید موقت debug استفاده می‌کند. قبل از انتشار اندروید بعدی یک کلید پایدار در Secrets تنظیم کن. تغییر کلید ممکن است نصب مجدد و جفت‌سازی دوباره بخواهد. Android Receiver جزو خروجی‌های موردنیاز نیست.
