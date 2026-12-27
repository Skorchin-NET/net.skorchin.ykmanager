// iPhone interest form. Calls a Supabase RPC; the list itself is not readable with
// this public key.
(function () {
  const API = 'https://rbjcctbmyepiybatxfnt.supabase.co/rest/v1/rpc/';
  const KEY = 'sb_publishable_XoH7gGTI51BJgwwuTbDwZg_tK9wiVWt';

  const rpc = (name, body) => fetch(API + name, {
    method: 'POST',
    headers: { apikey: KEY, 'Content-Type': 'application/json' },
    body: JSON.stringify(body || {})
  }).then(async (r) => {
    const data = await r.json().catch(() => ({}));
    if (!r.ok) throw new Error(data.message || 'request_failed');
    return data;
  });

  // Which post sent this visitor (fobhelm.com/?ref=reddit-yubikey), kept for the session.
  const REF_KEY = 'fobhelm_ref';
  const urlRef = (new URLSearchParams(location.search).get('ref') || '').toLowerCase().replace(/[^a-z0-9_-]/g, '').slice(0, 40);
  try { if (urlRef) sessionStorage.setItem(REF_KEY, urlRef); } catch (_) {}
  let ref = urlRef;
  try { ref = ref || sessionStorage.getItem(REF_KEY) || ''; } catch (_) {}
  const source = ref ? 'fobhelm.com?ref=' + ref : 'fobhelm.com';

  const iosForm = document.getElementById('iosForm');
  if (iosForm) {
    const iosMsg = document.getElementById('iosMsg');
    const iosBtn = document.getElementById('iosBtn');
    const iosSay = (text, kind) => { iosMsg.textContent = text; iosMsg.className = 'form-msg ' + (kind || ''); };
    iosForm.addEventListener('submit', async (e) => {
      e.preventDefault();
      if (iosForm.website.value) return; // bot trap
      const email = iosForm.email.value.trim();
      if (!/^[^@\s]+@[^@\s]+\.[^@\s]+$/.test(email)) { iosSay('Enter a valid email.', 'err'); iosForm.email.focus(); return; }
      iosBtn.disabled = true; iosSay('Saving…');
      try {
        const r = await rpc('join_ios_interest', { p_email: email, p_source: source });
        iosSay(r.already ? "You're already on the iPhone list. Thanks." : "Thanks. We'll email you if an iPhone version is built.", 'ok');
        if (!r.already) iosForm.reset();
      } catch (err) {
        iosSay(err.message === 'invalid_email' ? 'Enter a valid email.' : 'Something went wrong. Please try again in a minute.', 'err');
      } finally { iosBtn.disabled = false; }
    });
  }
})();
