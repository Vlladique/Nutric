# Схемы Nutric

## Архитектура

```mermaid
flowchart LR
  UI["MainActivity + Ui<br/>Экраны, формы, навигация"]
  Nutrition["Nutrition<br/>Пропорция и сумма КБЖУ"]
  Store["Store<br/>SQLite дневник, рецепт, справочник, аккаунт"]
  PhotoApi["PhotoApi<br/>JPEG-запрос, список названий"]
  Server["Python-сервер<br/>MobileNetV2 на компьютере"]
  UI --> Controller[DiaryController]
  Controller --> Store
  Controller --> View[DiaryView]
  Store --> Job[SyncJob]
  Job --> Sync[DiarySync]
  Sync <-->|POST /sync| Server
  UI --> Nutrition
  UI --> Store
  UI --> PhotoApi
  PhotoApi <-->|HTTP| Server
```

## База данных

```mermaid
erDiagram
  ACCOUNT ||--o{ MEAL : "owner, логическая связь"
  ACCOUNT ||--o{ RECIPE : "owner, логическая связь"
  ACCOUNT ||--o{ PRODUCT : "owner, для своих продуктов"
  RECIPE ||--o{ INGREDIENT : recipe_id
  PRODUCT ||--o{ INGREDIENT : product_id
  ACCOUNT ||--o{ PHOTO_CACHE : owner
  PHOTO_CACHE {
    int owner
    text fingerprint
    text labels
    int saved
  }
  ACCOUNT {
    int id PK
    text login UK
    blob salt
    blob hash
    blob recovery
  }
  MEAL {
    int id PK
    int owner
    text day
    text name
    real grams
    blob photo
    int note_only
    text uid
    int version
    int dirty
    int deleted
  }
  RECIPE {
    int id PK
    int owner
    text name
    real cooked
  }
  PRODUCT {
    int id PK
    int owner
    text name
  }
  INGREDIENT {
    int id PK
    int recipe_id FK
    int product_id FK
    text name
    real grams
  }
```

Гостевые записи имеют `owner = 0`, общие продукты справочника имеют `owner = -1`. Связи через `owner` фильтруются в `Store.java`. SQLite проверяет внешние ключи таблицы `ingredient`. Продукты, ингредиенты и записи хранят поля `kcal`, `protein`, `fat` и `carbs` на 100 г. Поле `note_only` выделяет справочные заметки, видимые в истории и исключённые из итогов питания и CSV.

## Обмен данными

После включения обмена клиент отправляет в POST /sync список changes с изменёнными порциями. Сервер проверяет код подключения и возвращает entries. Поля uid и version определяют запись и её версию. При конфликте побеждает большая версия по часам устройства, при равенстве сохраняется серверная. Часы устройств должны быть согласованы. Удаление передаётся флагом deleted. Только подтверждённая версия снимается с очереди dirty. Обмен запускается при входе, запуске, изменении порции или вручную. Полный ответ ограничен 4 МБ.

Сервер хранит данные в SQLite внутри .nutric-sync. Фото, заметки, рецепты и пароли не передаются. Кэш распознавания хранит названия по отпечатку JPEG и адресу сервера. Для нового снимка нужен доступ к серверу.

## Проверки

`python3 tests/photo_api_check.py` и `python3 tests/sync_check.py` проверяют API. Для проверки на эмуляторе установите отладочную и тестовую сборки командой `./gradlew installDebug installDebugAndroidTest`, затем запустите `python3 tests/sync_check.py --android`. Нужны adb в PATH и свободный порт 18203 на компьютере. Тест использует две базы в оперативной памяти и временный сервер.
