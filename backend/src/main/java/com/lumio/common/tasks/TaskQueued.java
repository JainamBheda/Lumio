package com.lumio.common.tasks;

/** A task of this kind is due now. {@link TaskWorker} claims it once the transaction that added it commits. */
record TaskQueued(String kind) { }
