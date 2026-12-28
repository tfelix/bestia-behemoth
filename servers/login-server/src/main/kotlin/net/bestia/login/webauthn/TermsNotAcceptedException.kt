package net.bestia.login.webauthn

import net.bestia.login.terms.TermsOfUse

/** Named to the page, like [UnknownCredentialException]: a page opened before the terms changed has to be reloaded. */
class TermsNotAcceptedException(acceptedVersion: String?) :
  WebAuthnException("Sign-up accepted terms $acceptedVersion, current are ${TermsOfUse.VERSION}")
