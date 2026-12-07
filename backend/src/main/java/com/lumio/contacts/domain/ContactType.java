package com.lumio.contacts.domain;

/** What kind of address it is, from the address itself and the words around it. */
public enum ContactType {
	/** A person whose context says they handle hiring: recruiter, talent or HR. */
	RECRUITER,
	/** A person named as the hiring manager or the role's lead. */
	HIRING_MANAGER,
	/** A person's address with no hiring context. */
	EMPLOYEE,
	/** A hiring inbox such as careers@, jobs@ or hr@. */
	GENERIC_INBOX,
	/** A general inbox such as info@ or contact@. */
	GENERAL_INBOX;

	public boolean person() {
		return this == RECRUITER || this == HIRING_MANAGER || this == EMPLOYEE;
	}

	public boolean inbox() {
		return this == GENERIC_INBOX || this == GENERAL_INBOX;
	}
}
