/**
 * The candidate's connected Gmail account: the OAuth grant (gmail.send only, plus the openid and email identity
 * scopes that tell Lumio which address it is), sealed tokens, and sending one finished MIME message when the outreach
 * send queue asks. It never reads, lists or changes mail.
 *
 * <p>Organized into {@code api}, {@code domain}, and {@code infrastructure} packages. This module uses the auth API.
 * Other modules must not import {@code com.lumio.gmail.domain} or {@code com.lumio.gmail.infrastructure}.
 */
package com.lumio.gmail;
