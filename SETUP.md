# Настройка входа и лимита (один раз, ~10 минут, бесплатно)

Своего сервера не нужно: вход и лимит работают через Firebase (бесплатный тариф Spark).

## 1. Проект Firebase
1. Открой https://console.firebase.google.com и создай проект (Google Analytics можно отключить).
2. Добавь Android-приложение:
   - Имя пакета: com.mp3tomidi.app
   - SHA-1: F8:50:26:6C:04:EF:07:49:3B:A2:58:CF:77:D8:4B:25:E4:C0:EF:D7
   Этот ключ лежит в проекте (app/debug.keystore), поэтому SHA-1 не меняется между сборками.

## 2. Вход
Authentication -> Sign-in method:
- включи Email/Password
- включи Google (укажи свою почту поддержки)

## 3. google-services.json
Project settings -> Your apps -> скачай google-services.json УЖЕ ПОСЛЕ включения Google
(в нём должен быть блок oauth_client) и положи в папку app/ :
app/google-services.json

## 4. База (хранит лимит)
1. Firestore Database -> Create database (регион любой, режим production).
2. Вкладка Rules -> вставь содержимое файла firestore.rules -> Publish.

## 5. Сборка
Actions -> Build APK -> Run workflow (или любой push в main) -> Artifacts -> mp3-to-midi-apk.

## Как это работает
- Регистрация по почте: приходит письмо со ссылкой, без подтверждения вход закрыт.
- Лимит 10 конвертаций в сутки хранится в Firestore на аккаунт (по почте), сутки считаются по UTC.
- Правила Firestore сами не дают записать больше 10 и не дают подделать дату (время берётся серверное).
- Нужен интернет: и для входа, и для проверки лимита.
