package com.lumio.common.events;

import java.util.UUID;

/**
 * An account is about to be deleted, inside the deleting transaction and before any of its rows are removed. Modules
 * that hold something outside the database for the account (a grant at Google, for example) read what they need now
 * and undo it once the transaction commits.
 */
public record AccountDeleting(UUID userId) { }
