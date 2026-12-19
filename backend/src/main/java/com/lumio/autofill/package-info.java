/**
 * The form helper's API, used by the browser extension in {@code extension/}: the candidate's own answers for the form
 * they have open, their CV file, keeping an answer they ticked, and recording an application they say they sent. It is
 * reached only with an extension key, and never submits anything.
 *
 * <p>Organized into {@code api} and {@code domain} packages; it stores nothing itself. Other modules must not import
 * {@code com.lumio.autofill.domain}.
 */
package com.lumio.autofill;
