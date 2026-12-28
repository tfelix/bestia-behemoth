'use strict';

// The browser is the WebAuthn client. Everything platform-specific - Windows Hello, Touch ID,
// iCloud Keychain, a YubiKey, a phone over QR - happens inside navigator.credentials, which is why
// the game itself needs no per-OS code.

(function () {
  const app = document.getElementById('app');
  const sessionId = app.dataset.session;
  const intent = app.dataset.intent;
  const fromWebClient = app.dataset.client === 'web_client';

  const panels = {
    actions: document.getElementById('actions'),
    register: document.getElementById('register-form'),
    recover: document.getElementById('recover-form'),
    kit: document.getElementById('recovery-kit'),
    pending: document.getElementById('recovery-pending'),
    security: document.getElementById('security'),
    done: document.getElementById('done')
  };

  const lead = document.getElementById('lead');
  const statusLine = document.getElementById('status');
  const errorLine = document.getElementById('error');
  const continueButton = document.getElementById('continue-button');
  const kitSaved = document.getElementById('kit-saved');

  /** The account the page is about, once known: typed in, or read from the security overview. */
  let accountName = null;
  let kit = null;
  let overview = null;

  function show(element) {
    element.classList.remove('hidden');
  }

  function hide(element) {
    element.classList.add('hidden');
  }

  function showOnly() {
    const wanted = new Set(arguments);

    for (const key of Object.keys(panels)) {
      if (wanted.has(key)) {
        show(panels[key]);
      } else {
        hide(panels[key]);
      }
    }
  }

  function setStatus(text) {
    statusLine.textContent = text;
  }

  function setError(text) {
    errorLine.textContent = text;
    show(errorLine);
  }

  function clearError() {
    errorLine.textContent = '';
    hide(errorLine);
  }

  function setBusy(busy) {
    for (const button of document.querySelectorAll('button')) {
      button.disabled = busy;
    }

    if (!busy) {
      gateContinue();
    }
  }

  /** A recovery code on screen keeps the player here until they say it is saved. */
  function gateContinue() {
    continueButton.disabled = kit !== null && !kitSaved.checked;
  }

  function formatTime(iso) {
    return new Date(iso).toLocaleString(undefined, { dateStyle: 'medium', timeStyle: 'short' });
  }

  async function post(path, body) {
    const response = await fetch(path, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(body),
      credentials: 'same-origin'
    });

    const payload = await response.json().catch(function () {
      return {};
    });

    if (!response.ok) {
      throw new Error(payload.error || 'Request failed');
    }

    return payload;
  }

  // --- bot check -------------------------------------------------------------------------
  // A self-hosted ALTCHA proof of work: the device searches a number the server can check at once. No third party
  // sees the player, and nobody has to click on pictures. The server makes the search longer while it is under load.

  const SOLVERS = Math.min(navigator.hardwareConcurrency || 2, 4);
  let nextProof = null;
  let nextProofReady = false;

  async function solveProof() {
    const response = await fetch('/api/v1/webauthn/challenge', { credentials: 'same-origin' });
    if (!response.ok) {
      throw new Error('proof_of_work');
    }

    const challenge = await response.json();
    const startedAt = performance.now();
    const number = await searchNumber(challenge);

    const payload = {
      algorithm: challenge.algorithm,
      challenge: challenge.challenge,
      number: number,
      salt: challenge.salt,
      signature: challenge.signature,
      took: Math.round(performance.now() - startedAt)
    };

    return { payload: btoa(JSON.stringify(payload)), expiresAt: expiresOf(challenge.salt) };
  }

  function searchNumber(challenge) {
    return new Promise(function (resolve, reject) {
      const workers = [];
      let searching = SOLVERS;

      function stopAll() {
        for (const worker of workers) {
          worker.terminate();
        }
      }

      for (let i = 0; i < SOLVERS; i++) {
        const worker = new Worker('/js/pow-worker.js');

        worker.onmessage = function (event) {
          if (event.data.number !== null) {
            stopAll();
            resolve(event.data.number);
          } else if (--searching === 0) {
            stopAll();
            reject(new Error('proof_of_work'));
          }
        };
        worker.onerror = function () {
          stopAll();
          reject(new Error('proof_of_work'));
        };

        workers.push(worker);
        worker.postMessage({
          challenge: challenge.challenge,
          salt: challenge.salt,
          maxnumber: challenge.maxnumber,
          start: i,
          step: SOLVERS
        });
      }
    });
  }

  /** The challenge carries its expiry, in epoch seconds, as a parameter of its salt. */
  function expiresOf(salt) {
    const expires = new URLSearchParams(salt.split('?')[1] || '').get('expires');
    return expires ? Number(expires) * 1000 : 0;
  }

  /** Solved ahead, while the player reads the page, so pressing a button rarely waits. */
  function prepareProof() {
    nextProofReady = false;
    nextProof = solveProof();
    nextProof.then(
      function () {
        nextProofReady = true;
      },
      function () {}
    );
  }

  async function takeProof(fresh) {
    const shownStatus = statusLine.textContent;
    if (fresh || !nextProofReady) {
      setStatus('Checking that you are not a bot. This can take a few seconds...');
    }

    try {
      let proof = fresh || !nextProof ? null : await nextProof.catch(function () {
        return null;
      });

      // A few seconds of margin for the way to the server.
      if (!proof || proof.expiresAt < Date.now() + 5000) {
        proof = await solveProof();
      }

      return proof.payload;
    } finally {
      setStatus(shownStatus);
      prepareProof();
    }
  }

  /** Starts a ceremony. A refused check gets one fresh try: the server may have raised the difficulty meanwhile. */
  async function postWithProof(path, body) {
    try {
      return await post(path, Object.assign({ altcha: await takeProof(false) }, body));
    } catch (e) {
      if (e.message !== 'proof_of_work') {
        throw e;
      }

      return post(path, Object.assign({ altcha: await takeProof(true) }, body));
    }
  }

  // --- base64url plumbing -----------------------------------------------------------------
  // parseCreationOptionsFromJSON / parseRequestOptionsFromJSON / toJSON reached Baseline in March
  // 2025 and do all of this natively. The manual paths below are the fallback for a browser that
  // predates them; they are the same transformation, written out.

  function b64uToBuffer(value) {
    const padded = value.replace(/-/g, '+').replace(/_/g, '/');
    const raw = atob(padded + '='.repeat((4 - (padded.length % 4)) % 4));
    const bytes = new Uint8Array(raw.length);

    for (let i = 0; i < raw.length; i++) {
      bytes[i] = raw.charCodeAt(i);
    }

    return bytes.buffer;
  }

  function bufferToB64u(buffer) {
    const bytes = new Uint8Array(buffer);
    let binary = '';

    for (let i = 0; i < bytes.length; i++) {
      binary += String.fromCharCode(bytes[i]);
    }

    return btoa(binary).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '');
  }

  function decodeDescriptors(descriptors) {
    return (descriptors || []).map(function (descriptor) {
      return Object.assign({}, descriptor, { id: b64uToBuffer(descriptor.id) });
    });
  }

  function parseCreationOptions(json) {
    if (window.PublicKeyCredential && PublicKeyCredential.parseCreationOptionsFromJSON) {
      return PublicKeyCredential.parseCreationOptionsFromJSON(json);
    }

    return Object.assign({}, json, {
      challenge: b64uToBuffer(json.challenge),
      user: Object.assign({}, json.user, { id: b64uToBuffer(json.user.id) }),
      excludeCredentials: decodeDescriptors(json.excludeCredentials)
    });
  }

  function parseRequestOptions(json) {
    if (window.PublicKeyCredential && PublicKeyCredential.parseRequestOptionsFromJSON) {
      return PublicKeyCredential.parseRequestOptionsFromJSON(json);
    }

    return Object.assign({}, json, {
      challenge: b64uToBuffer(json.challenge),
      allowCredentials: decodeDescriptors(json.allowCredentials)
    });
  }

  function serializeRegistration(credential) {
    if (typeof credential.toJSON === 'function') {
      return credential.toJSON();
    }

    return {
      id: credential.id,
      type: credential.type,
      rawId: bufferToB64u(credential.rawId),
      authenticatorAttachment: credential.authenticatorAttachment,
      response: {
        clientDataJSON: bufferToB64u(credential.response.clientDataJSON),
        attestationObject: bufferToB64u(credential.response.attestationObject),
        transports: credential.response.getTransports ? credential.response.getTransports() : []
      },
      clientExtensionResults: credential.getClientExtensionResults()
    };
  }

  function serializeAssertion(credential) {
    if (typeof credential.toJSON === 'function') {
      return credential.toJSON();
    }

    return {
      id: credential.id,
      type: credential.type,
      rawId: bufferToB64u(credential.rawId),
      authenticatorAttachment: credential.authenticatorAttachment,
      response: {
        clientDataJSON: bufferToB64u(credential.response.clientDataJSON),
        authenticatorData: bufferToB64u(credential.response.authenticatorData),
        signature: bufferToB64u(credential.response.signature),
        userHandle: credential.response.userHandle ? bufferToB64u(credential.response.userHandle) : null
      },
      clientExtensionResults: credential.getClientExtensionResults()
    };
  }

  // --- ceremonies -------------------------------------------------------------------------

  async function login() {
    clearError();
    setBusy(true);
    setStatus('Waiting for your passkey...');

    try {
      const options = await postWithProof('/api/v1/webauthn/assert/options', { session_id: sessionId });

      // allowCredentials arrives empty. That is what makes the browser offer its own account
      // picker, and what puts "use a phone or tablet" on the list when no local passkey matches.
      const assertion = await navigator.credentials.get({
        publicKey: parseRequestOptions(options.public_key)
      });

      setStatus('Signing you in...');

      const result = await post('/api/v1/webauthn/assert/verify', {
        ceremony_id: options.ceremony_id,
        credential: serializeAssertion(assertion)
      });

      if (intent === 'manage') {
        await openSecurity();
      } else {
        signedIn('You are signed in', null);
        showOwnerRecoveryNotice(result.recovery_pending_until);
        await offerPasskeyOnThisDevice(assertion);
      }
    } catch (e) {
      handleCeremonyError(e, 'Sign-in failed. Please try again.');
    } finally {
      setBusy(false);
    }
  }

  async function createCredential(optionsPath, optionsBody, verifyPath, needsProof) {
    const options = needsProof ? await postWithProof(optionsPath, optionsBody) : await post(optionsPath, optionsBody);

    const credential = await navigator.credentials.create({
      publicKey: parseCreationOptions(options.public_key)
    });

    setStatus('Finishing up...');

    return post(verifyPath, {
      ceremony_id: options.ceremony_id,
      credential: serializeRegistration(credential)
    });
  }

  async function register(displayName) {
    clearError();
    setBusy(true);
    setStatus('Creating your passkey...');

    try {
      const result = await createCredential(
        '/api/v1/webauthn/register/options',
        { session_id: sessionId, display_name: displayName, accepted_terms_version: app.dataset.termsVersion },
        '/api/v1/webauthn/register/verify',
        true
      );
      accountName = displayName;
      signedIn('Your account is ready', result.recovery_code);
    } catch (e) {
      handleCeremonyError(e, 'That name may already be taken, or the passkey was not created.');
    } finally {
      setBusy(false);
    }
  }

  async function recover(displayName, recoveryCode) {
    clearError();
    setBusy(true);
    setStatus('Checking your recovery code...');

    try {
      const result = await createCredential(
        '/api/v1/webauthn/recover/options',
        { session_id: sessionId, display_name: displayName, recovery_code: recoveryCode },
        '/api/v1/webauthn/register/verify',
        true
      );
      accountName = displayName;

      if (result.authenticated) {
        signedIn('Your account has been recovered', result.recovery_code);
      } else {
        recoveryStarted(result.recovery_code, result.recovery_pending_until);
      }
    } catch (e) {
      handleCeremonyError(e, 'That name and recovery code did not match an account.');
    } finally {
      setBusy(false);
    }
  }

  async function addCredential() {
    clearError();
    setBusy(true);
    setStatus('Creating another passkey...');

    try {
      await createCredential(
        '/api/v1/webauthn/credentials/options',
        { session_id: sessionId },
        '/api/v1/webauthn/credentials/verify',
        false
      );

      if (overview) {
        await loadSecurity();
      }
      setStatus('The new passkey is saved to your account.');
    } catch (e) {
      handleCeremonyError(e, 'The passkey could not be added.');
    } finally {
      setBusy(false);
    }
  }

  /**
   * Authenticated, but not yet returned to the game. The authorization code is only minted when the
   * player presses continue, because it lives a minute and saving a recovery code takes longer than that.
   */
  function signedIn(heading, recoveryCode) {
    document.getElementById('done-heading').textContent = heading;
    setStatus('');
    showOnly('done');

    if (recoveryCode) {
      showKit(recoveryCode);
    }
  }

  /**
   * A sign-in with a phone or a security key leaves this device without a passkey, so every later
   * sign-in here needs that other device again. That makes a passkey on this device the better
   * offer than the generic "second passkey" one. Skipped where this device cannot hold a passkey,
   * such as Firefox on Linux: there the offer would only lead back to the phone.
   */
  async function offerPasskeyOnThisDevice(assertion) {
    if (assertion.authenticatorAttachment !== 'cross-platform') {
      return;
    }

    const deviceCanHoldPasskey = await PublicKeyCredential.isUserVerifyingPlatformAuthenticatorAvailable()
      .catch(function () {
        return false;
      });

    if (deviceCanHoldPasskey) {
      document.getElementById('add-credential-button').textContent = 'Add a passkey on this device';
      document.getElementById('done-hint').textContent =
        'You signed in with your phone or a security key. With a passkey on this device, ' +
        'you will not need the other device next time.';
    }
  }

  /** Whoever recovers has nothing to continue to yet: their passkey works once the wait is over. */
  function recoveryStarted(recoveryCode, pendingUntil) {
    document.getElementById('pending-heading').textContent = 'Your recovery has started';
    document.getElementById('pending-text').textContent =
      'Your new passkey works from ' + formatTime(pendingUntil) + '. Until then the account\'s current ' +
      'passkeys keep working, and their owner can cancel the recovery. Sign in again after that time.';
    hide(document.getElementById('pending-cancel'));

    lead.textContent = 'You can close this page once your new recovery code is saved.';
    setStatus('');
    showOnly('pending');
    showKit(recoveryCode);
  }

  /** Someone spent the recovery code; the owner still holding a passkey may stop them. */
  function showOwnerRecoveryNotice(pendingUntil) {
    if (!pendingUntil) {
      hide(panels.pending);
      return;
    }

    document.getElementById('pending-heading').textContent = 'Someone is recovering this account';
    document.getElementById('pending-text').textContent =
      'Your recovery code was used. On ' + formatTime(pendingUntil) + ' the passkey made with it replaces all ' +
      'of yours, and you lose access. If this was not you, cancel it now.';
    show(document.getElementById('pending-cancel'));
    show(panels.pending);
  }

  async function cancelRecovery() {
    clearError();
    setBusy(true);

    try {
      const result = await post('/api/v1/account/security/recovery/cancel', { session_id: sessionId });
      accountName = result.display_name;
      hide(panels.pending);
      showKit(result.recovery_code);
      setStatus('The recovery is cancelled. The code it used no longer works; here is your new one.');

      if (overview) {
        await loadSecurity();
      }
    } catch (e) {
      setError('The recovery could not be cancelled. Start again from the game or the app.');
    } finally {
      setBusy(false);
    }
  }

  // --- recovery code -------------------------------------------------------------------------

  function showKit(code) {
    kit = { name: accountName || '', code: code, issued: new Date() };
    document.getElementById('kit-name').textContent = kit.name || '(your account name)';
    document.getElementById('kit-code').textContent = code;
    kitSaved.checked = false;
    show(panels.kit);
    gateContinue();
  }

  function kitText() {
    return [
      'Bestia recovery code',
      '',
      'Account name:  ' + kit.name,
      'Recovery code: ' + kit.code,
      'Made:          ' + kit.issued.toLocaleString(),
      '',
      'If you lose every passkey, open the sign-in page, choose "I have lost all my passkeys" and enter',
      'both lines above. The code works once. Keep it where nobody else can read it.',
      ''
    ].join('\n');
  }

  function downloadKit() {
    const link = document.createElement('a');
    link.href = URL.createObjectURL(new Blob([kitText()], { type: 'text/plain' }));
    link.download = 'bestia-recovery-code.txt';
    link.click();
    URL.revokeObjectURL(link.href);
  }

  async function copyKit() {
    try {
      await navigator.clipboard.writeText(kitText());
      setStatus('Copied.');
    } catch (e) {
      setStatus('Copying is blocked here. Select the code and copy it by hand.');
    }
  }

  // --- account security ------------------------------------------------------------------------

  const EVENT_TEXT = {
    ACCOUNT_CREATED: 'Account created',
    SIGNED_IN: 'Signed in',
    PASSKEY_ADDED: 'Passkey added',
    PASSKEY_RENAMED: 'Passkey renamed',
    PASSKEY_REMOVED: 'Passkey removed',
    RECOVERY_CODE_ISSUED: 'New recovery code made',
    RECOVERY_CODE_USED: 'Recovery code used, all sessions ended',
    RECOVERY_PENDING: 'Recovery passkey created, waiting',
    RECOVERY_CANCELLED: 'Recovery cancelled',
    RECOVERY_COMPLETED: 'Recovery completed, older passkeys removed'
  };

  async function openSecurity() {
    await loadSecurity();
    document.getElementById('done-heading').textContent = '';
    hide(document.getElementById('add-credential-button'));
    hide(document.getElementById('show-security'));
    hide(document.getElementById('done-hint'));
    lead.textContent = 'Your passkeys, your recovery code, and what happened on this account lately.';
    setStatus('');
    showOnly('security', 'done');
    showOwnerRecoveryNotice(overview.recovery_pending_until);
  }

  async function loadSecurity() {
    overview = await post('/api/v1/account/security/overview', { session_id: sessionId });
    accountName = overview.display_name;
    renderSecurity();
  }

  function passkeyName(passkey) {
    if (passkey.label) {
      return passkey.label;
    }

    return (passkey.synced ? 'Synced passkey' : 'Passkey on one device or security key') +
      ', added ' + formatTime(passkey.created_at);
  }

  function renderSecurity() {
    document.getElementById('security-name').textContent = 'Account: ' + (overview.display_name || '');

    const list = document.getElementById('passkeys');
    list.replaceChildren();

    for (const passkey of overview.passkeys) {
      const item = document.createElement('li');
      const title = document.createElement('div');
      title.textContent = passkeyName(passkey);

      const meta = document.createElement('div');
      meta.className = 'meta';
      const facts = [];
      if (passkey.current) facts.push('used for this sign-in');
      if (passkey.recovery) facts.push('made with the recovery code, works from ' + formatTime(overview.recovery_pending_until));
      if (passkey.role === 'GUEST') facts.push('guest until ' + formatTime(passkey.expires_at));
      facts.push(passkey.last_used_at ? 'last used ' + formatTime(passkey.last_used_at) : 'never used');
      meta.textContent = facts.join(' · ');

      const actions = document.createElement('div');
      actions.className = 'actions';
      actions.appendChild(actionLink('Rename', function () {
        renamePasskey(passkey);
      }));
      if (!passkey.current && !passkey.recovery) {
        actions.appendChild(actionLink('Remove', function () {
          removePasskey(passkey);
        }));
      }

      item.append(title, meta, actions);
      list.appendChild(item);
    }

    const codeState = document.getElementById('security-code-state');
    codeState.className = overview.has_recovery_code ? 'hint-block' : 'warning';
    codeState.textContent = overview.has_recovery_code
      ? 'You have a recovery code. Making a new one makes the old one stop working.'
      : 'You have no unused recovery code. Without one, losing your passkeys loses the account.';

    const events = document.getElementById('events');
    events.replaceChildren();
    for (const event of overview.events) {
      const item = document.createElement('li');
      const passkey = overview.passkeys.find(function (p) {
        return p.id === event.passkey_id;
      });
      let text = formatTime(event.at) + ' - ' + (EVENT_TEXT[event.type] || event.type);
      if (event.client) text += event.client === 'WEB_CLIENT' ? ', web client' : ', game';
      if (passkey && event.type !== 'RECOVERY_CODE_ISSUED') {
        text += ' (' + passkeyName(passkey) + ')';
      }
      item.textContent = text;
      events.appendChild(item);
    }
  }

  function actionLink(text, onClick) {
    const button = document.createElement('button');
    button.type = 'button';
    button.className = 'link';
    button.textContent = text;
    button.addEventListener('click', onClick);
    return button;
  }

  async function securityCall(path, body, failure) {
    clearError();
    setBusy(true);

    try {
      return await post(path, Object.assign({ session_id: sessionId }, body));
    } catch (e) {
      setError(failure);
      return null;
    } finally {
      setBusy(false);
    }
  }

  async function renamePasskey(passkey) {
    const label = window.prompt('Name this passkey, for example "Phone" or "YubiKey".', passkey.label || '');
    if (label === null) return;

    const result = await securityCall(
      '/api/v1/account/security/passkeys/rename',
      { passkey_id: passkey.id, label: label },
      'The name was not saved. Use at most 64 characters.'
    );
    if (result) {
      overview = result;
      renderSecurity();
    }
  }

  async function removePasskey(passkey) {
    if (!window.confirm('Remove "' + passkeyName(passkey) + '"? It will no longer sign in to this account.')) return;

    const result = await securityCall(
      '/api/v1/account/security/passkeys/remove',
      { passkey_id: passkey.id },
      'The passkey could not be removed. This session may have expired.'
    );
    if (result) {
      overview = result;
      renderSecurity();
    }
  }

  async function newRecoveryCode() {
    if (overview.has_recovery_code && !window.confirm('Your current recovery code will stop working. Continue?')) return;

    const result = await securityCall(
      '/api/v1/account/security/recovery-code',
      {},
      'No new code was made. This session may have expired.'
    );
    if (result) {
      showKit(result.recovery_code);
      await loadSecurity();
    }
  }

  // --- leaving ---------------------------------------------------------------------------------

  async function returnToClient() {
    clearError();
    setBusy(true);
    setStatus(fromWebClient ? 'Returning to the app...' : 'Returning to the game...');

    try {
      const result = await post('/api/v1/auth/session/complete', { session_id: sessionId });

      // A plain http navigation to a loopback address or the app. No browser gates this the way
      // they gate a custom scheme, so no extra click is needed.
      window.location.href = result.redirect_to;
    } catch (e) {
      setBusy(false);
      setStatus('');
      setError('This sign-in has expired. Start again from the ' + (fromWebClient ? 'app.' : 'game.'));
    }
  }

  function handleCeremonyError(e, fallback) {
    setStatus('');

    // NotAllowedError is what the browser reports both for a cancelled prompt and for a timeout,
    // and neither is worth alarming anyone about.
    if (e && e.name === 'NotAllowedError') {
      setError('No passkey was used. You can try again.');
      return;
    }

    if (e && e.name === 'InvalidStateError') {
      setError('This device already has a passkey for that account. Try signing in instead.');
      return;
    }

    if (e && e.message === 'unknown_credential') {
      setError("This passkey isn't registered on this server. Create an account or use recovery instead.");
      return;
    }

    if (e && e.message === 'proof_of_work') {
      setError('The bot check did not pass. Please try again.');
      return;
    }

    if (e && e.message === 'terms_not_accepted') {
      setError('The terms have changed since you opened this page. Reload it, then read and accept them again.');
      return;
    }

    if (e && e.message === 'recovery_pending') {
      setError('This passkey was made during a recovery. It works once the waiting period you were shown is over.');
      return;
    }

    setError(fallback);
  }

  // --- wiring -----------------------------------------------------------------------------

  if (!window.PublicKeyCredential) {
    hide(panels.actions);
    setError(
      'This browser cannot use passkeys. Try a current version of Chrome, Edge, Firefox or Safari.'
    );
    return;
  }

  continueButton.textContent = fromWebClient ? 'Return to the app' : 'Continue to the game';

  document.getElementById('login-button').addEventListener('click', login);

  document.getElementById('show-register').addEventListener('click', function () {
    clearError();
    showOnly('register');
    document.getElementById('display-name').focus();
  });

  document.getElementById('show-recover').addEventListener('click', function () {
    clearError();
    showOnly('recover');
    document.getElementById('recover-name').focus();
  });

  for (const button of document.querySelectorAll('[data-back]')) {
    button.addEventListener('click', function () {
      clearError();
      showOnly('actions');
    });
  }

  panels.register.addEventListener('submit', function (event) {
    event.preventDefault();
    const name = document.getElementById('display-name').value.trim();

    if (name.length < 3) {
      setError('Pick an account name of at least three characters.');
      return;
    }

    register(name);
  });

  panels.recover.addEventListener('submit', function (event) {
    event.preventDefault();
    const name = document.getElementById('recover-name').value.trim();
    const code = document.getElementById('recover-code').value.trim();

    if (name.length < 3 || code.length < 8) {
      setError('Enter both your account name and your full recovery code.');
      return;
    }

    recover(name, code);
  });

  continueButton.addEventListener('click', returnToClient);
  kitSaved.addEventListener('change', gateContinue);
  document.getElementById('kit-download').addEventListener('click', downloadKit);
  document.getElementById('kit-copy').addEventListener('click', copyKit);
  document.getElementById('pending-cancel').addEventListener('click', cancelRecovery);
  document.getElementById('add-credential-button').addEventListener('click', addCredential);
  document.getElementById('security-add').addEventListener('click', addCredential);
  document.getElementById('security-new-code').addEventListener('click', newRecoveryCode);
  document.getElementById('show-security').addEventListener('click', async function () {
    clearError();
    setBusy(true);
    try {
      await openSecurity();
    } catch (e) {
      setError('The security page could not be opened. This sign-in may have expired.');
    } finally {
      setBusy(false);
    }
  });

  prepareProof();

  if (intent === 'register') {
    showOnly('register');
    document.getElementById('display-name').focus();
  } else if (intent === 'manage') {
    lead.textContent = 'Confirm with your passkey to manage your account.';
    hide(document.getElementById('show-register'));
    showOnly('actions');
  } else {
    showOnly('actions');
  }
})();
