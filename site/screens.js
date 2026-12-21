// Renders Material 3 interface previews of FobHelm screens (sample data).
(function () {
  const ms = (n) => `<span class="ms">${n}</span>`;
  const ir = (l, v) => `<div class="ir"><span>${l}</span><span>${v}</span></div>`;
  const status = `<div class="sb"><span>9:41</span><span class="sb-r">${ms('nfc')}${ms('signal_cellular_alt')}${ms('wifi')}${ms('battery_full')}</span></div>`;
  const bar = (title, link = 'usb', actions = ms('refresh')) =>
    `<div class="tb"><span class="ib">${ms('menu')}</span><span class="t${title.length > 20 ? ' xlong' : title.length > 14 ? ' long' : ''}">${title}</span>
     <span class="chip">${ms(link)}${link === 'usb' ? 'USB' : 'NFC'}</span><span class="ib">${actions}</span></div>${strip(link)}`;
  const strip = (link = 'usb') => `<div class="cstrip">${ms(link)}YubiKey 5C NFC · 31415926 · ${link === 'usb' ? 'USB' : 'NFC'} · ready</div>`;
  const shell = (inner, extra = '') => `<div class="scr">${status}${inner}${extra}</div>`;
  const tries = (left, total) => `<div class="tries${left <= 3 ? ' low' : ''}"><span>${left} of ${total} tries left</span><i style="--w:${Math.round(100 * left / total)}%"></i></div>`;

  const ring = (left, period = 30) => {
    const c = 2 * Math.PI * 10, off = c * (1 - left / period);
    return `<span class="ring"><svg width="26" height="26"><circle cx="13" cy="13" r="10" fill="none" stroke="#49454f" stroke-width="3"/>
      <circle cx="13" cy="13" r="10" fill="none" stroke="#9bd469" stroke-width="3" stroke-dasharray="${c}" stroke-dashoffset="${off}" stroke-linecap="round"/></svg><b>${left}</b></span>`;
  };

  // deterministic pseudo-TOTP digits per account + time window (display only)
  const code = (seed) => {
    const w = Math.floor(Date.now() / 30000);
    let h = (seed * 2654435761 + w * 40503) >>> 0;
    h = (h ^ (h >>> 13)) >>> 0; h = Math.imul(h, 0x5bd1e995) >>> 0; h = (h ^ (h >>> 15)) >>> 0;
    const s = String(h % 1000000).padStart(6, '0');
    return s.slice(0, 3) + ' ' + s.slice(3);
  };
  const accounts = [
    { i: 'G', n: 'GitHub', s: 'alex', pin: true, seed: 11 },
    { i: 'P', n: 'Proton', s: 'alex@proton.me', pin: true, seed: 23 },
    { i: 'A', n: 'AWS', s: 'root · 1234-5678', seed: 37 },
    { i: 'C', n: 'Cloudflare', s: 'admin', seed: 41 },
    { i: 'V', n: 'Vercel', s: 'alex-dev', touch: true, seed: 53 },
    { i: 'D', n: 'Discord', s: 'alex', seed: 67 },
  ];
  const accRow = (a, left) => `<div class="acc"><span class="av">${a.i}</span>
    <span class="m"><span class="n">${a.pin ? ms('star') : ''}${a.n}</span><span class="s">${a.s}</span></span>
    ${a.touch ? `<span class="touch">${ms('touch_app')}Touch</span>` : `<span class="code">${code(a.seed)}</span>${ring(left)}`}</div>`;

  const S = {
    home: () => shell(bar('Home') + `<div class="body">
      <div class="card"><h5>YubiKey 5C NFC</h5>
        ${ir('Firmware', '5.7.4')}${ir('Serial number', '31415926')}${ir('Part number', '—')}${ir('FIPS series', 'No')}${ir('Security Key', 'No')}${ir('Config locked', 'No')}${ir('Auto-eject', 'off')}${ir('Chal-resp timeout', '15 s')}</div>
      <div class="card"><h5>Applications</h5>
        <div class="trow h"><span>Application</span><span>USB</span><span>NFC</span></div>
        ${['OTP', 'FIDO U2F', 'FIDO2', 'OATH', 'PIV', 'OpenPGP', 'YubiHSM Auth'].map((a, k) =>
          `<div class="trow"><span>${a}</span><span class="ck${k === 6 ? ' off' : ''}">${k === 6 ? '' : ms('check')}</span><span class="ck${k === 6 || k === 0 ? ' off' : ''}">${k === 6 || k === 0 ? '' : ms('check')}</span></div>`).join('')}
      </div></div>`),

    accounts: (left) => shell(bar('Authenticator codes', 'usb', ms('more_vert')) + `<div class="body">
      <div class="search">${ms('search')}Search</div>
      ${accounts.map((a) => accRow(a, left)).join('')}
      </div>`, `<span class="fab">${ms('qr_code_scanner')}</span>`),

    passkeys: () => shell(bar('Passkeys') + `<div class="body">
      <div class="card"><h5>Passkey provider</h5>${ir('Status', 'On · Chrome ready')}<div class="hint">FobHelm appears as "YubiKey (FobHelm)" in Android's sign-in sheet.</div></div>
      <div class="card"><h5>FIDO2</h5>${ir('Versions', 'FIDO_2_1, FIDO_2_0, U2F_V2')}${ir('AAGUID', 'a25342c0-3cdc-4414…')}${ir('PIN', 'Set')}${tries(8, 8)}${ir('Min PIN length', '6')}${ir('Passkeys stored', '4')}${ir('Free passkey slots', '96')}
        <div class="btnrow"><span class="ob">Change PIN</span><span class="ob">Security settings</span></div></div>
      <div class="card"><h5>Passkeys on this key</h5>
        ${[['github.com', 'alex'], ['google.com', 'alex.m'], ['microsoft.com', 'alex@outlook.com'], ['example.com', 'admin']].map(([r, u]) =>
          `<div class="ir"><span>${r}</span><span>${u}</span></div>`).join('')}
        <div class="hint" style="margin-top:6px">Tap a passkey for its full record.</div></div></div>`),

    piv: () => shell(bar('Smart card') + `<div class="body">
      <div class="card"><h5>PIV</h5>${ir('Version', '5.7.4')}${tries(3, 3)}${ir('Management key', 'Protected by PIN')}</div>
      <div class="card"><h5>9a · Authentication</h5>${ir('Subject', 'CN=Alex Morgan')}${ir('Issuer', 'CN=Alex Morgan')}${ir('Valid to', '2029-12-03')}${ir('Key type', 'ECC P-256')}${ir('Origin', 'Generated')}${ir('PIN policy', 'Once')}${ir('Touch policy', 'Cached')}${ir('SHA-256', '4F:A1:0C:9E:73:2B…')}
        <div class="btnrow"><span class="ob">Export</span><span class="ob">Delete</span></div></div>
      <div class="card"><h5>9c · Digital signature</h5><div class="hint">Empty</div><div class="btnrow"><span class="fb">Generate</span><span class="ob">Import</span></div></div>
      <div class="card"><h5>9d · Key management</h5><div class="hint">Empty</div></div></div>`),

    hsm: () => shell(bar('YubiHSM Auth') + `<div class="body">
      <div class="card"><h5>YubiHSM Auth</h5>${ir('Management key', '8 of 8 tries left')}${ir('Credentials', '2 of 32')}
        <div class="btnrow"><span class="ob">Add from password</span><span class="ob">Generate EC P-256</span></div></div>
      <div class="card"><h5>hsm-admin</h5>${ir('Type', 'AES-128 (symmetric)')}${ir('Touch required', 'yes')}${tries(8, 8)}
        <div class="btnrow"><span class="ob">Change password</span><span class="ob">Delete</span></div></div>
      <div class="card"><h5>hsm-ops</h5>${ir('Type', 'EC P-256 (asymmetric)')}${ir('Touch required', 'no')}${tries(8, 8)}
        <div class="btnrow"><span class="ob">Save public key</span><span class="ob">Delete</span></div></div></div>`),

    slots: () => shell(bar('OTP slots') + `<div class="body">
      <div class="card"><h5>Slot 1 · short touch <span class="slot-tag">Programmed</span></h5>
        ${ir('Type', 'Yubico OTP')}${ir('Determined', 'Captured USB output')}${ir('Triggered by', 'Touch')}${ir('Recorded type', 'Yubico OTP · v2.40')}
        <div class="btnrow"><span class="ob">Identify this slot</span><span class="ob">Update settings</span></div></div>
      <div class="card"><h5>Slot 2 · long touch <span class="slot-tag">Programmed</span></h5>
        ${ir('Type', 'HMAC-SHA1 chal-resp')}${ir('Triggered by', 'Challenge')}${ir('Determined', 'Challenge-response test')}
        <div class="btnrow"><span class="ob">Calculate HMAC</span><span class="ob">Swap</span><span class="ob">Delete</span></div></div>
      <div class="card"><h5>NFC output</h5>${ir('NDEF slot', 'Slot 1')}${ir('Format', 'URI')}<div class="btnrow"><span class="fb">Configure slot 1</span><span class="ob">OTP decoder</span></div></div></div>`),

    recipe: () => shell(bar('Batch setup', 'usb', ms('more_vert')) + `<div class="body">
      <div class="card"><h5>Preview: "Team laptop key"</h5>${ir('Key', 'YubiKey 5 NFC')}${ir('Serial', '28734190')}${ir('Firmware', '5.4.3')}</div>
      <div class="card">
        <div class="step"><span class="ms ok">check_circle</span><div>Slot 2: HMAC-SHA1 challenge-response<small>Now: empty · After: programmed</small></div></div>
        <div class="step"><span class="ms ok">check_circle</span><div>FIDO2 PIN<small>Now: not set · After: set</small></div></div>
        <div class="step"><span class="ms sk">do_not_disturb_on</span><div>OATH password<small>Skipped: already set on this key</small></div></div>
        <div class="step"><span class="ms ok">check_circle</span><div>PIV management key<small>Random key per key, protected by PIN</small></div></div>
        <div class="step"><span class="ms ok">check_circle</span><div>Applications<small>NFC: OTP off · runs last</small></div></div>
      </div>
      <div class="warnbox">${ms('warning')}Existing slot credentials will be overwritten and cannot be recovered.</div>
      <div class="btnrow"><span class="fb">Apply 4 changes</span><span class="ob">Cancel</span></div></div>`),

    drawer: () => shell(bar('Home') + `<div class="body"><div class="card"><h5>YubiKey 5C NFC</h5>${ir('Firmware', '5.7.4')}</div></div>`,
      `<div class="scrim"></div><div class="drawer"><div class="dh">FobHelm</div><div class="ds">${ms('usb')}YubiKey 5C NFC · 31415926</div>
        ${[['home', 'Home', '', 1], ['password', 'Authenticator codes', 'OATH · TOTP and HOTP'], ['fingerprint', 'Passkeys', 'FIDO2 · sign-in without passwords'], ['fingerprint', 'Fingerprints', 'YubiKey Bio only', 0, 1]]
          .map(([i, t, sub, on, off]) => `<div class="di${on ? ' on' : ''}${off ? ' off' : ''}">${ms(i)}<span>${t}${sub ? `<small>${sub}</small>` : ''}</span></div>`).join('')}
        <div class="dsec">Advanced</div>
        ${[['badge', 'Smart card', 'PIV certificates and keys'], ['lock', 'OpenPGP', 'Signing, encryption and SSH keys'], ['dns', 'YubiHSM Auth', 'Credentials for YubiHSM 2 sessions'], ['key', 'OTP slots', 'Yubico OTP, static password, challenge-response'], ['apps', 'Interfaces', 'Turn applications on or off for USB and NFC'], ['playlist_add_check', 'Batch setup', 'Recipes to set up many keys the same way'], ['list_alt', 'Key report', 'Everything on this key, to print or share']]
          .map(([i, t, sub]) => `<div class="di">${ms(i)}<span>${t}<small>${sub}</small></span></div>`).join('')}
        <div class="dline"></div><div class="di">${ms('settings')}Settings</div><div class="di">${ms('help')}Help &amp; troubleshooting</div><div class="di">${ms('info')}About &amp; legal</div></div>`),

    nfc: (left) => shell(`<div class="prog"><i></i></div>` + bar('Authenticator codes', 'nfc', ms('more_vert')) + `<div class="body">
      <div class="search">${ms('search')}Search</div>${accounts.slice(0, 5).map((a) => accRow(a, left)).join('')}</div>`,
      `<div class="sheet-scrim"></div><div class="sheet nfcsheet"><div class="grab"></div><div class="nfcwave"><i></i><i></i><i></i>${ms('contactless')}</div>
        <h6>Hold your key to the phone</h6><p>Hold your key against the back of the phone to read accounts.</p>
        <div class="hint">Hold it flat against the middle of the back of the phone, near the camera on most phones, until it is read. Remove a thick or metal case if nothing happens.</div>
        <div class="btnrow"><span class="ob">Cancel</span><span class="fb">Try USB again</span></div></div>`),

    help: () => shell(bar('Help & troubleshooting') + `<div class="body">
      <div class="card"><h5>USB status</h5>${ir('Device', 'YubiKey OTP+FIDO+CCID')}${ir('Vendor', '0x1050 (Yubico)')}${ir('Access', 'Granted')}${ir('Open on plug-in', 'On')}${ir('Last key read', 'fw 5.7.4')}</div>
      <div class="card"><h5>Recent reads</h5>
        ${ir('Smart card', 'OK · 84 ms')}${ir('OTP', 'OK · 41 ms')}${ir('FIDO', 'OK · 112 ms')}${ir('Management', 'OK · 23 ms')}
        <div class="btnrow"><span class="ob">Reconnect USB</span><span class="ob">Copy</span></div></div>
      <div class="card"><h5>Phone blocks the YubiKey on USB</h5><div class="hint">Samsung Auto Blocker, Block USB connections while locked, and Android Advanced Protection can all cut a plugged-in key off.</div>
        <div class="btnrow"><span class="ob">Open security settings</span></div></div></div>`),

    sheet: () => `<div class="scr">${status}<div class="site"><div class="lg">github</div><div class="f">Username or email</div><div class="pb">Sign in with a passkey</div></div>
      <div class="sheet-scrim"></div><div class="sheet"><div class="grab"></div><h6>Use your saved passkey for github.com?</h6><div class="sd">Choose a passkey</div>
        <div class="opt"><span class="oi"><img src="assets/icon.png" alt=""></span><span><b>YubiKey (FobHelm)</b><small>alex</small></span></div>
        <div class="opt dim"><span class="oi" style="background:#4a4458;color:#e8def8">${ms('key')}</span><span><b>Google Password Manager</b><small>No passkeys for this site</small></span></div>
        <div class="opt dim"><span class="oi" style="background:#4a4458;color:#e8def8">${ms('qr_code_2')}</span><span><b>Use another device</b><small>Scan a QR code</small></span></div>
      </div></div>`,
  };

  const captions = {
    home: 'Home shows form factor, firmware, serial, lock state and timeouts, plus which applications are on over USB and NFC.',
    accounts: 'Authenticator codes refresh automatically over USB. Starred accounts are pinned to the top, and touch-required accounts calculate on demand.',
    passkeys: 'Check FIDO2 PIN status and free slots, then unlock to list and delete the passkeys stored on the key.',
    piv: 'Smart card shows PIN tries as a bar that turns red at three or fewer. Every PIV slot shows its certificate, key type, origin and PIN/touch policy. Generate, import, export or delete from here.',
    slots: 'FobHelm identifies each OTP slot from its behavior, because YubiKeys never return a slot\'s secret or configuration.',
    hsm: 'YubiHSM Auth (new in v2.51, not yet tested on a key) keeps YubiHSM 2 login credentials on the key. Each one has its own password, and changing it needs firmware 5.8.',
    recipe: 'Recipes preview each step against the connected key before anything is written. Steps that are already set are skipped.',
    drawer: 'Everyday screens sit above an Advanced section, each with a one-line explanation. Screens the key doesn’t support stay listed, greyed out with the reason.',
    help: 'Help & troubleshooting shows live USB status, each read attempt with its timing and any error, and the phone settings that block YubiKeys.',
    nfc: 'When an NFC tap is needed, a bottom sheet says why and where to hold the key, and offers Try USB again when a key is plugged in.',
  };

  function paint(el, name) {
    const left = 30 - (Math.floor(Date.now() / 1000) % 30);
    el.innerHTML = S[name](left);
    el.setAttribute('role', 'img');
    el.setAttribute('aria-label', `FobHelm ${name} screen preview`);
  }
  const phones = [...document.querySelectorAll('.phone[data-screen]')];
  phones.forEach((p) => paint(p, p.dataset.screen));
  // live tick for code countdowns
  setInterval(() => phones.forEach((p) => { if (['accounts', 'nfc'].includes(p.dataset.screen)) paint(p, p.dataset.screen); }), 1000);

  const tour = document.getElementById('tourPhone');
  const cap = document.getElementById('tourCaption');
  const tabs = [...document.querySelectorAll('.tour-tabs button')];
  const select = (btn) => {
    tabs.forEach((b) => b.setAttribute('aria-selected', b === btn ? 'true' : 'false'));
    tour.dataset.screen = btn.dataset.s;
    paint(tour, btn.dataset.s);
    cap.textContent = captions[btn.dataset.s];
  };
  tabs.forEach((b) => b.addEventListener('click', () => select(b)));
  select(tabs[0]);

  // lightbox for real screenshots
  const lb = document.getElementById('lightbox');
  const lbImg = document.getElementById('lbImg');
  const lbCap = document.getElementById('lbCap');
  document.querySelectorAll('.shot-btn').forEach((b) => b.addEventListener('click', () => {
    const img = b.querySelector('img');
    lbImg.src = b.dataset.full; lbImg.alt = img.alt;
    const cap = b.closest('figure').querySelector('figcaption b');
    lbCap.textContent = cap ? cap.textContent : '';
    if (lb.showModal) lb.showModal(); else lb.setAttribute('open', '');
  }));
  lb.querySelector('.lb-close').addEventListener('click', () => lb.close());
  lb.addEventListener('click', (e) => { if (e.target === lb) lb.close(); });
})();
