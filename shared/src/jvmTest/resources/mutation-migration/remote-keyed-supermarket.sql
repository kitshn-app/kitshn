-- Room v1 schema from 9494e438.
CREATE TABLE IF NOT EXISTS `supermarket` (`id` INTEGER NOT NULL, `name` TEXT NOT NULL, `description` TEXT, PRIMARY KEY(`id`));
CREATE TABLE IF NOT EXISTS `supermarket_category_to_supermarket` (`id` INTEGER NOT NULL, `supermarketId` INTEGER NOT NULL, `categoryLocalId` INTEGER NOT NULL, `order` INTEGER NOT NULL, PRIMARY KEY(`id`), FOREIGN KEY(`supermarketId`) REFERENCES `supermarket`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE , FOREIGN KEY(`categoryLocalId`) REFERENCES `supermarket_category`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE );
CREATE INDEX IF NOT EXISTS `index_supermarket_category_to_supermarket_supermarketId` ON `supermarket_category_to_supermarket` (`supermarketId`);
CREATE INDEX IF NOT EXISTS `index_supermarket_category_to_supermarket_categoryLocalId` ON `supermarket_category_to_supermarket` (`categoryLocalId`);
