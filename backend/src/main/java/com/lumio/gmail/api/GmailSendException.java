package com.lumio.gmail.api;

/**
 * Gmail did not take a message. {@link Kind} tells the send queue whether the message may have gone out; the message
 * of this exception is only a short code, never a token, an address or Google's reply.
 */
public class GmailSendException extends RuntimeException {

	private static final long serialVersionUID = 1L;

	public enum Kind {
		/** No connection, or sending from Gmail is switched off. Not sent. */
		NOT_CONNECTED(false),
		/** Google no longer accepts the grant; the candidate must connect again. Not sent. */
		RECONNECT(false),
		/** Gmail asked to slow down. Not sent. */
		RATE_LIMITED(false),
		/** Gmail refused this message (bad address, too large...). Not sent. */
		REFUSED(false),
		/** Gmail could not be reached at all. Not sent. */
		UNREACHABLE(false),
		/** The request reached Gmail but no clear answer came back: it may have been sent. */
		UNKNOWN(true);

		private final boolean maybeSent;

		Kind(boolean maybeSent) {
			this.maybeSent = maybeSent;
		}

		public boolean maybeSent() {
			return maybeSent;
		}
	}

	private final Kind kind;

	public GmailSendException(Kind kind) {
		super(kind.name(), null, false, false);
		this.kind = kind;
	}

	public Kind kind() {
		return kind;
	}
}
