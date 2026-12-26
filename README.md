# Backend

Backend Java/Spring Boot برای API پلتفرم است. Java 25، Maven و MySQL 8.4 لازم‌اند. تنظیمات اتصال دیتابیس از `spring.datasource.*` خوانده می‌شود و Flyway مهاجرت‌های `src/main/resources/db/migration` را اجرا می‌کند. مهاجرت‌های موفق را تغییر ندهید؛ تغییر schema با نسخه جدید انجام شود.

## ساختار کد

- `config/`: پیکربندی Spring، امنیت و persistence
- `dao/`: Spring Data JPA repositories و queryهای persistence
- `dto/`: قراردادهای انتقال داده API
- `model/`: entityها و مدل‌های دامنه
- `service/<domain>/`: منطق کاربردی هر حوزه
- `web/controller/`: endpointهای REST و کنترل دسترسی سطح controller
- `integration/`: درگاه‌ها و اتصال‌های بیرونی

## احراز هویت و مجوز

احراز هویت Bearer و زمینه tenant توسط Spring Security انجام می‌شود. Method Security فعال است و endpointهای tenant با `@PreAuthorize` به مجوزهای رجیستری متصل‌اند. `AuthorizationService` تخصیص نقش/مجوز و فعال‌بودن tenant و ماژول را بررسی می‌کند.

مدیر محلی در پروفایل `local` یا `dev` از همه مجوزها و ماژول‌های فعال استفاده می‌کند. هنگام provisioning tenant نیز نقش مدیر همه موارد فعال رجیستری را دریافت می‌کند. این bootstrap محلی فقط برای توسعه است.

پروفایل کاربر شامل نام، نام خانوادگی، نشانی، شماره تماس، تاریخ تولد و کد ملی است. مسیر `/api/v1/tenant/users/me` برای خواندن و ویرایش پروفایل کاربر جاری به مجوزهای `identity.profile.read` و `identity.profile.update` نیاز دارد.

## اجرا و آزمون

از پوشه `backend` فرمان `mvn spring-boot:run` را اجرا کنید. آزمون‌های وابسته به MySQL به متغیرهای `MYSQL_TEST_URL`, `MYSQL_TEST_USERNAME`, و `MYSQL_TEST_PASSWORD` نیاز دارند. نتیجه آزمون‌های اجراشده و آزمون‌های نیازمند MySQL در [راهنمای تحویل](../docs/PROJECT_HANDOFF.md) جدا ثبت می‌شود.

جزئیات قراردادها در مستندهای حوزه داخل `../docs/` آمده است. پوشه‌های `database/` و `scripts/` در این backend وجود ندارند؛ schema فقط از migrationهای Flyway مدیریت می‌شود.
