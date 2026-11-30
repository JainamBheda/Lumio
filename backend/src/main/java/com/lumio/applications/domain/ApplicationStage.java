package com.lumio.applications.domain;
public enum ApplicationStage {
	SAVED, PREPARING, APPLIED, ASSESSMENT, INTERVIEW, OFFER, REJECTED, WITHDRAWN, CLOSED_NO_RESPONSE;
	public boolean canTransitionTo(ApplicationStage next) {
		return switch(this) {
			case SAVED -> next == PREPARING || next == APPLIED || next == WITHDRAWN;
			case PREPARING -> next == SAVED || next == APPLIED || next == WITHDRAWN;
			case APPLIED -> next == ASSESSMENT || next == INTERVIEW || next == OFFER || next == REJECTED || next == WITHDRAWN || next == CLOSED_NO_RESPONSE;
			case ASSESSMENT -> next == INTERVIEW || next == OFFER || next == REJECTED || next == WITHDRAWN || next == CLOSED_NO_RESPONSE;
			case INTERVIEW -> next == OFFER || next == REJECTED || next == WITHDRAWN || next == CLOSED_NO_RESPONSE;
			case OFFER -> next == WITHDRAWN;
			case REJECTED, WITHDRAWN, CLOSED_NO_RESPONSE -> false;
		};
	}
}
