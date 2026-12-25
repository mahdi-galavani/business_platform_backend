param(
    [string]$DatabaseUrl = 'jdbc:mysql://localhost:3306/business_platform',
    [string]$DatabaseUsername = 'root',
    [string]$MavenPath
)

$ErrorActionPreference = 'Stop'
$backendPath = (Resolve-Path (Join-Path $PSScriptRoot '..')).Path

$mavenCommand = $null
if ($MavenPath) {
    $candidate = if (Test-Path -LiteralPath $MavenPath -PathType Container) { Join-Path $MavenPath 'bin\mvn.cmd' } else { $MavenPath }
    if (Test-Path -LiteralPath $candidate -PathType Leaf) { $mavenCommand = (Resolve-Path -LiteralPath $candidate).Path }
} else {
    foreach ($commandName in @('mvn.cmd', 'mvn')) {
        $found = Get-Command $commandName -ErrorAction SilentlyContinue | Select-Object -First 1
        if ($found) { $mavenCommand = $found.Source; break }
    }
    if (-not $mavenCommand) {
        foreach ($rootName in @('MAVEN_HOME', 'M2_HOME')) {
            $mavenRoot = [Environment]::GetEnvironmentVariable($rootName, 'Process')
            if ($mavenRoot) {
                $candidate = Join-Path $mavenRoot 'bin\mvn.cmd'
                if (Test-Path -LiteralPath $candidate -PathType Leaf) { $mavenCommand = (Resolve-Path -LiteralPath $candidate).Path; break }
            }
        }
    }
}
if (-not $mavenCommand) {
    throw 'Maven پیدا نشد. Maven را نصب و در PATH قرار دهید، یا با -MavenPath مسیر پوشه نصب یا فایل mvn.cmd را بدهید.'
}

$javaCommand = Get-Command java -ErrorAction SilentlyContinue | Select-Object -First 1
if (-not $javaCommand) { throw 'Java پیدا نشد. JDK 25 را نصب و در PATH قرار دهید.' }
$javaVersionOutput = (& $javaCommand.Source -version 2>&1 | Out-String)
if ($javaVersionOutput -notmatch 'version "(?<major>\d+)') { throw 'نسخه Java قابل تشخیص نیست؛ JDK 25 لازم است.' }
if ([int]$Matches.major -lt 25) { throw "Java $($Matches.major) پیدا شد؛ این پروژه به JDK 25 یا جدیدتر نیاز دارد." }

function Read-RequiredValue([string]$Prompt) {
    while ($true) {
        $value = Read-Host $Prompt
        if (-not [string]::IsNullOrWhiteSpace($value)) { return $value.Trim() }
        Write-Host 'این مقدار الزامی است.' -ForegroundColor Yellow
    }
}

function Read-SecretText([string]$Prompt) {
    $secureValue = Read-Host $Prompt -AsSecureString
    $pointer = [Runtime.InteropServices.Marshal]::SecureStringToBSTR($secureValue)
    try { return [Runtime.InteropServices.Marshal]::PtrToStringBSTR($pointer) }
    finally { [Runtime.InteropServices.Marshal]::ZeroFreeBSTR($pointer) }
}

$tenantName = Read-RequiredValue 'نام سازمان'
$adminUsername = Read-RequiredValue 'نام کاربری مدیر اولیه'
$adminPassword = Read-SecretText 'گذرواژه مدیر اولیه (حداقل ۱۲ نویسه)'
$adminPasswordAgain = Read-SecretText 'تکرار گذرواژه'
if ($adminPassword -ne $adminPasswordAgain) { throw 'گذرواژه‌ها یکسان نیستند.' }
if ($adminPassword.Length -lt 12) { throw 'گذرواژه باید حداقل ۱۲ نویسه داشته باشد.' }
if ([Text.Encoding]::UTF8.GetByteCount($adminPassword) -gt 72) { throw 'گذرواژه با UTF-8 نباید بیشتر از ۷۲ بایت باشد.' }

$dbPassword = Read-SecretText "گذرواژه حساب دیتابیس برنامه ($DatabaseUsername)"
$provisioningUsername = Read-RequiredValue 'نام کاربری provisioner موقت'
$provisioningPassword = Read-SecretText 'گذرواژه حساب provisioner موقت'

Write-Host ''
Write-Host "سازمان '$tenantName' و مدیر '$adminUsername' در دیتابیس business_platform ساخته می‌شوند." -ForegroundColor Cyan
Write-Host 'این عملیات یک‌باره است و برای tenant تکراری اجرا نکنید.'
$confirmation = Read-Host 'برای ادامه CREATE_TENANT را وارد کنید'
if ($confirmation -cne 'CREATE_TENANT') { throw 'عملیات لغو شد.' }

$environmentNames = @(
    'DATABASE_URL', 'DATABASE_USERNAME', 'DATABASE_PASSWORD',
    'PROVISIONING_DATABASE_URL', 'PROVISIONING_DATABASE_USERNAME', 'PROVISIONING_DATABASE_PASSWORD',
    'PLATFORM_PROVISIONING_ENABLED', 'PLATFORM_PROVISIONING_CONFIRMATION', 'PLATFORM_WEB_APPLICATION_TYPE',
    'PLATFORM_TENANT_NAME', 'PLATFORM_TENANT_LOCALE', 'PLATFORM_TENANT_TIME_ZONE', 'PLATFORM_TENANT_CURRENCY',
    'PLATFORM_INITIAL_ADMIN_USERNAME', 'PLATFORM_INITIAL_ADMIN_PASSWORD'
)
$previousValues = @{}
foreach ($name in $environmentNames) { $previousValues[$name] = [Environment]::GetEnvironmentVariable($name, 'Process') }

try {
    $env:DATABASE_URL = $DatabaseUrl
    $env:DATABASE_USERNAME = $DatabaseUsername
    $env:DATABASE_PASSWORD = $dbPassword
    $env:PROVISIONING_DATABASE_URL = $DatabaseUrl
    $env:PROVISIONING_DATABASE_USERNAME = $provisioningUsername
    $env:PROVISIONING_DATABASE_PASSWORD = $provisioningPassword
    $env:PLATFORM_PROVISIONING_ENABLED = 'true'
    $env:PLATFORM_PROVISIONING_CONFIRMATION = 'CREATE_TENANT'
    $env:PLATFORM_WEB_APPLICATION_TYPE = 'none'
    $env:PLATFORM_TENANT_NAME = $tenantName
    $env:PLATFORM_TENANT_LOCALE = 'fa-IR'
    $env:PLATFORM_TENANT_TIME_ZONE = 'Asia/Tehran'
    $env:PLATFORM_TENANT_CURRENCY = 'IRR'
    $env:PLATFORM_INITIAL_ADMIN_USERNAME = $adminUsername
    $env:PLATFORM_INITIAL_ADMIN_PASSWORD = $adminPassword

    Push-Location $backendPath
    try {
        & $mavenCommand spring-boot:run
        if ($LASTEXITCODE -ne 0) { throw "Provisioning با کد $LASTEXITCODE متوقف شد؛ خروجی Maven را بررسی کنید." }
    }
    finally { Pop-Location }

    Write-Host ''
    Write-Host 'Provisioning تمام شد. UUID سازمان در خروجی بک‌اند با عبارت Provisioned tenant ثبت شده است.' -ForegroundColor Green
    Write-Host "ورود: نام کاربری '$adminUsername'، گذرواژه‌ای که همین‌جا وارد کردید، و UUID سازمان."
    Write-Host 'برای اجرای API ورود، بک‌اند را در اجرای عادی با IDENTITY_ENABLED=true راه‌اندازی کنید.'
}
finally {
    foreach ($name in $environmentNames) {
        [Environment]::SetEnvironmentVariable($name, $previousValues[$name], 'Process')
    }
    $adminPassword = $null
    $adminPasswordAgain = $null
    $dbPassword = $null
    $provisioningPassword = $null
}
