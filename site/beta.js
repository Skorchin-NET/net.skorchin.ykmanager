// Google Play closed-test signup. Calls two Supabase RPCs; the signups table itself
// is not readable with this public key.
(function () {
  const API = 'https://rbjcctbmyepiybatxfnt.supabase.co/rest/v1/rpc/';
  const KEY = 'sb_publishable_XoH7gGTI51BJgwwuTbDwZg_tK9wiVWt';
  const LIMIT = 25;
  const form = document.getElementById('betaForm');
  if (!form) return;
  const msg = document.getElementById('betaMsg');
  const btn = document.getElementById('betaBtn');
  const spots = document.getElementById('betaSpots');

  const rpc = (name, body) => fetch(API + name, {
    method: 'POST',
    headers: { apikey: KEY, 'Content-Type': 'application/json' },
    body: JSON.stringify(body || {})
  }).then(async (r) => {
    const data = await r.json().catch(() => ({}));
    if (!r.ok) throw new Error(data.message || 'request_failed');
    return data;
  });

  const showSpots = (left) => {
    if (typeof left !== 'number') return;
    spots.textContent = left > 0
      ? `${left} of ${LIMIT} lifetime spots left.`
      : `All ${LIMIT} lifetime spots are taken. You can still join the test.`;
  };
  rpc('beta_spots_left').then(showSpots).catch(() => {});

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
      const r = await rpc('join_beta', { p_name: name, p_email: email, p_device: form.device.value.trim() || null, p_source: 'ykmanager.com' });
      showSpots(r.spots_left);
      const perk = r.lifetime ? ' You have one of the 25 free lifetime spots.' : ' The lifetime spots are taken, but you are on the test list.';
      const next = ' Watch your inbox for the Google Play opt-in link.';
      say((r.already ? `You're already signed up as tester #${r.position}.` : `You're in. You're tester #${r.position}.`) + perk + next, 'ok');
      if (!r.already) form.reset();
    } catch (err) {
      say(err.message === 'invalid_email' ? 'Enter a valid Google account email.'
        : 'Something went wrong. Please try again in a minute.', 'err');
    } finally { btn.disabled = false; }
  });
})();
