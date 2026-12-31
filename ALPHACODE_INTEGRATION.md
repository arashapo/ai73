# اتصال مستقیم ChatUI به AlphaCode در Termux

ChatUI هیچ وب‌سایت، مرورگر، HTTP server، WebSocket یا API bridge اجرا نمی‌کند.

## روش اتصال
- ChatUI از API رسمی Termux با نام `RUN_COMMAND` استفاده می‌کند.
- برای هر پیام، فرمان `~/alphacode/alphacode run --json` در محیط خود Termux اجرا می‌شود.
- شناسه نشست خروجی ذخیره می‌شود و پیام بعدی با `--resume` به همان نشست ادامه پیدا می‌کند.
- خروجی و خطا از طریق `PendingIntent` رسمی Termux به ChatUI برمی‌گردد.
- دکمه توقف برای فرایند فعال در Termux سیگنال توقف می‌فرستد.

## پیش‌نیاز
1. AlphaCode در مسیر `~/alphacode/alphacode` نصب باشد.
2. Termux اجازه اجرای فرمان خارجی داشته باشد: `allow-external-apps=true`.
3. مجوز **Run commands in Termux environment** برای ChatUI در تنظیمات اندروید فعال باشد.

## محدودیت
خروجی هر فرمان پس از پایان آن به ChatUI تحویل می‌شود؛ این روش به‌جای استریم زنده، از اجرای مستقیم یک فرمان برای هر پیام استفاده می‌کند.
