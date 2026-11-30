-- Room v1 schema from 49f12283.
CREATE TABLE IF NOT EXISTS `ShoppingItemEntity` (`id` INTEGER NOT NULL, `list_recipe` INTEGER, `shopping_lists` TEXT NOT NULL, `food` TEXT NOT NULL, `unit` TEXT, `amount` REAL NOT NULL, `order` INTEGER NOT NULL, `checked` INTEGER NOT NULL, `created_by` TEXT NOT NULL, `created_at` TEXT, `list_recipe_data` TEXT, PRIMARY KEY(`id`));
CREATE TABLE IF NOT EXISTS `ShoppingTransactionEntity` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `entryId` INTEGER NOT NULL, `action` TEXT NOT NULL, `payload` TEXT, `timestamp` INTEGER NOT NULL);
