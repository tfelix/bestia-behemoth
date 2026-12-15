'use strict';

// Searches the number of an ALTCHA challenge: the one whose SHA-256 of salt + number is the challenge. Each worker
// tries every `step`-th number from `start`, so several of them share one search. A worker keeps the page
// responsive while the device works.

self.onmessage = async function (event) {
  const task = event.data;
  const target = hexToBytes(task.challenge);
  const encoder = new TextEncoder();

  for (let number = task.start; number <= task.maxnumber; number += task.step) {
    const digest = await crypto.subtle.digest('SHA-256', encoder.encode(task.salt + number));

    if (equals(new Uint8Array(digest), target)) {
      self.postMessage({ number: number });
      return;
    }
  }

  self.postMessage({ number: null });
};

function hexToBytes(hex) {
  const bytes = new Uint8Array(hex.length / 2);

  for (let i = 0; i < bytes.length; i++) {
    bytes[i] = parseInt(hex.substr(i * 2, 2), 16);
  }

  return bytes;
}

function equals(a, b) {
  if (a.length !== b.length) {
    return false;
  }

  for (let i = 0; i < a.length; i++) {
    if (a[i] !== b[i]) {
      return false;
    }
  }

  return true;
}
