package de.kitshn.sync

import de.kitshn.AppDatabase

/** Each relationship supplies its usage check and the corresponding alias repair together. */
internal class MutationReferences(db: AppDatabase) {
    private class Relation(
        val target: MutationType,
        val uses: suspend (Int) -> Boolean,
        val redirect: suspend (Int, Int) -> Unit,
    )

    private val relations = listOf(
        Relation(MutationType.FOOD, db.shoppingDao()::usesFood, db.shoppingDao()::redirectFood),
        Relation(MutationType.UNIT, db.shoppingDao()::usesUnit, db.shoppingDao()::redirectUnit),
        Relation(MutationType.UNIT, db.foodDao()::usesUnit, db.foodDao()::redirectUnit),
        Relation(MutationType.CATEGORY, db.foodDao()::usesCategory, db.foodDao()::redirectCategory),
        Relation(MutationType.CATEGORY, db.supermarketDao()::usesCategory) { alias, canonical ->
            db.supermarketDao().removeDuplicateMemberships(alias, canonical)
            db.supermarketDao().redirectCategory(alias, canonical)
        },
    ).groupBy { it.target }

    suspend fun inUse(type: MutationType, id: Int) = relations[type].orEmpty().any { it.uses(id) }

    suspend fun redirect(type: MutationType, alias: Int, canonical: Int) {
        relations[type].orEmpty().forEach { it.redirect(alias, canonical) }
    }
}
