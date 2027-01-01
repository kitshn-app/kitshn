package de.kitshn.ui.view.recipe.details

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Book
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Reorder
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import kitshn.shared.generated.resources.Res
import kitshn.shared.generated.resources.action_delete
import kitshn.shared.generated.resources.action_edit
import kitshn.shared.generated.resources.action_manage_recipe_books
import kitshn.shared.generated.resources.common_allocate_ingredients
import org.jetbrains.compose.resources.stringResource

@Composable
fun RecipeDetailsDropdown(
    expanded: Boolean,
    onEdit: () -> Unit,
    onManageRecipeBooks: () -> Unit,
    onAllocateIngredients: () -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit
) {
    DropdownMenu(
        expanded = expanded,
        shape = RoundedCornerShape(16.dp),
        onDismissRequest = {
            onDismiss()
        }
    ) {
        RecipeDetailsDropdownContent(
            onEdit = onEdit,
            onManageRecipeBooks = onManageRecipeBooks,
            onAllocateIngredients = onAllocateIngredients,
            onDelete = onDelete,
            onDismiss = onDismiss
        )
    }
}

@Composable
fun RecipeDetailsDropdownContent(
    onEdit: () -> Unit,
    onManageRecipeBooks: () -> Unit,
    onAllocateIngredients: () -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit
) {
    DropdownMenuItem(
        leadingIcon = {
            Icon(Icons.Rounded.Book, stringResource(Res.string.action_manage_recipe_books))
        },
        text = {
            Text(stringResource(Res.string.action_manage_recipe_books))
        },
        onClick = {
            onDismiss()
            onManageRecipeBooks()
        }
    )

    DropdownMenuItem(
        leadingIcon = {
            Icon(Icons.Rounded.Reorder, stringResource(Res.string.common_allocate_ingredients))
        },
        text = {
            Text(stringResource(Res.string.common_allocate_ingredients))
        },
        onClick = {
            onDismiss()
            onAllocateIngredients()
        }
    )

    DropdownMenuItem(
        leadingIcon = {
            Icon(Icons.Rounded.Edit, stringResource(Res.string.action_edit))
        },
        text = {
            Text(stringResource(Res.string.action_edit))
        },
        onClick = {
            onDismiss()
            onEdit()
        }
    )

    DropdownMenuItem(
        leadingIcon = {
            Icon(Icons.Rounded.Delete, stringResource(Res.string.action_delete))
        },
        text = {
            Text(stringResource(Res.string.action_delete))
        },
        onClick = {
            onDismiss()
            onDelete()
        }
    )
}
