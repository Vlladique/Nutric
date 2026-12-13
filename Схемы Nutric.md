# Схемы Nutric

## Архитектура

```mermaid
flowchart LR
  UI["MainActivity + Ui<br/>Экраны, формы, навигация"]
  Nutrition["Nutrition<br/>Пропорция и сумма КБЖУ"]
  Store["Store<br/>SQLite дневник, рецепт, справочник, аккаунт"]
  PhotoApi["PhotoApi<br/>JPEG-запрос, список названий"]
  Server["Python-сервер<br/>MobileNetV2 на компьютере"]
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
  ACCOUNT {
    int id PK
    text login UK
    blob salt
    blob hash
  }
  MEAL {
    int id PK
    int owner
    text day
    text name
    real grams
    blob photo
    int note_only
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
