package com.lumio.applications.domain;
public enum ApplicationStage {
	SAVED, APPLIED, INTERVIEW, OFFER, REJECTED, WITHDRAWN;
	public boolean canTransitionTo(ApplicationStage next) {
		return switch(this) {
			case SAVED -> next == APPLIED || next == WITHDRAWN;
			case APPLIED -> next == INTERVIEW || next == OFFER || next == REJECTED || next == WITHDRAWN;
			case INTERVIEW -> next == OFFER || next == REJECTED || next == WITHDRAWN;
			case OFFER -> next == WITHDRAWN;
			case REJECTED, WITHDRAWN -> false;
		};
	}
}
