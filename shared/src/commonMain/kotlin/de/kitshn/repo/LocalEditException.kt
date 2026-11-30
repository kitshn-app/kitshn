package de.kitshn.repo

internal enum class LocalEditIssue {
    INVALID_NAME, AMBIGUOUS_NAME, INVALID_AMOUNT, MISSING_REFERENCE, INACTIVE_SCOPE, AWAITING_SYNC
}

internal class LocalEditException(val issue: LocalEditIssue) : IllegalArgumentException(issue.name)
