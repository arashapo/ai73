# ChatUI-A73

رابط چت بومی اندروید برای اجرای AlphaCode نصب‌شده در Termux.

## رفتار برنامه
- با بازشدن ChatUI، از API رسمی Termux RUN_COMMAND، AlphaCode موجود روی گوشی را اجرا می‌کند.
- پس از آماده‌شدن سرویس محلی AlphaCode، خودکار متصل می‌شود.
- پیام و پاسخ در همین رابط چت نمایش داده می‌شوند.
- هنگام پردازش، دکمه ارسال به توقف تبدیل می‌شود.
- هیچ وب‌سایت عمومی یا سرور اینترنتی استفاده نمی‌شود؛ ارتباط فقط روی localhost گوشی است.

## پیش‌نیاز یک‌باره
1. در Termux فایل `~/.termux/termux.properties` باید شامل `allow-external-apps=true` باشد.
2. در تنظیمات اندروید، مجوز **Run commands in Termux environment** را برای ChatUI فعال کنید.
3. AlphaCode باید در مسیر `~/alphacode/alphacode` باشد و فرمان `./alphacode gui --web` را پشتیبانی کند.

فرمان ثابت اجرا:
`cd ~/alphacode && ./alphacode gui --web`

سرویس محلی فقط روی loopback گوشی در دسترس است. نصب کامپیوتر تغییری نمی‌کند.
فونت Vazirmatn نیز داخل APK قرار دارد و برای فارسی به اینترنت نیاز ندارد.

## ساخت
GitHub Actions پس از push، APK آزمایشی را با نام `ChatUI-A73-debug` می‌سازد.
