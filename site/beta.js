// Google Play closed-test signup. Calls two Supabase RPCs; the signups table itself
// is not readable with this public key.
(function () {
  const API = 'https://rbjcctbmyepiybatxfnt.supabase.co/rest/v1/rpc/';
  const KEY = 'sb_publishable_XoH7gGTI51BJgwwuTbDwZg_tK9wiVWt';
  const form = document.getElementById('betaForm');
  if (!form) return;
  const msg = document.getElementById('betaMsg');
  const btn = document.getElementById('betaBtn');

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

  const say = (text, kind) => { msg.textContent = text; msg.className = 'form-msg ' + (kind || ''); };

  form.addEventListener('submit', async (e) => {
    e.preventDefault();
    if (form.website.value) return; // bot trap
    const name = form.name.value.trim();
    const email = form.email.value.trim();
    if (!name) { say('Enter your name.', 'err'); form.name.focus(); return; }
    if (!/^[^@\s]+@[^@\s]+\.[^@\s]+$/.test(email)) { say('Enter a valid Google account email.', 'err'); form.email.focus(); return; }
    if (!document.getElementById('bAgree').checked) { say('Please confirm you can keep the test build installed for 14 days.', 'err'); return; }
    btn.disabled = true; say('Signing you up…');
    try {
      const r = await rpc('join_beta', { p_name: name, p_email: email, p_device: form.device.value.trim() || null, p_source: source });
      const next = ' Finish the two steps below to get the test build.';
      say((r.already ? `You're already signed up as tester #${r.position}.` : `You're in. You're tester #${r.position}.`) + next, 'ok');
      if (!r.already) form.reset();
      const steps = document.getElementById('betaNext');
      if (steps) { steps.hidden = false; steps.scrollIntoView({ behavior: 'smooth', block: 'nearest' }); }
    } catch (err) {
      say(err.message === 'invalid_email' ? 'Enter a valid Google account email.'
        : 'Something went wrong. Please try again in a minute.', 'err');
    } finally { btn.disabled = false; }
  });
})();
