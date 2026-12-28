// 이웃 관리와 설정
let group = null; // 보고 있는 그룹
let gathered = false; // 이웃을 새로 담았는지
const picked = new Set(); // 체크한 이웃

const members = () => S.neighbors.filter((n) => (n.group || '') === group);
const say = (msg) => { $('addCount').textContent = msg; };

function openDialog(settings) {
  $('addT').textContent = settings ? '설정' : '이웃 관리';
  $('gBox').hidden = settings;
  $('sBox').hidden = !settings;
  if (!$('addDlg').open) $('addDlg').showModal();
  document.querySelector('#addDlg .pbody').scrollTop = 0;
}
function openAdd() {
  picked.clear();
  const list = groupList();
  if (blog.startsWith('g:') && list.includes(blog.slice(2))) group = blog.slice(2);
  else if (!list.includes(group)) group = list[0] ?? null;
  $('myId').value = S.myId;
  say('');
  renderGroups();
  openDialog(false);
}
$('add').onclick = openAdd;
$('openSet').onclick = () => {
  document.querySelector(`#themes input[value=${themePref()}]`).checked = true;
  $('ver').textContent = `버전 ${Android.version()}`;
  $('allCm').disabled = !S.myId;
  Android.account();
  $('replySw').checked = repliesOn();
  if (!Android.hasBlogApp()) localStorage.removeItem('blogApp'); // 켜 둔 뒤에 블로그 앱을 지웠다
  $('appSw').checked = localStorage.getItem('blogApp') === 'on';
  openDialog(true);
};
$('addDone').onclick = () => $('addDlg').close();
$('addDlg').onclose = () => {
  if (gathered) blog = members().length ? 'g:' + group : ''; // 새로 담은 그룹을 바로 보여준다
  gathered = false;
  loadFeed();
};

// ---------- 그리기 ----------
function renderGroups() {
  $('groups').replaceChildren(...groupList().map((g) => {
    const count = S.neighbors.filter((n) => (n.group || '') === g).length;
    const onclick = () => { group = g; picked.clear(); say(''); renderGroups(); };
    return h('button', { 'aria-pressed': String(g === group), onclick }, `${label(g)} ${count}`);
  }));
  $('gMain').hidden = group === null;
  $('gNone').hidden = group !== null;
  if (group === null) return;
  const list = members();
  $('gTitle').textContent = `‘${label(group)}’에 이웃 담기`;
  $('gDel').hidden = !group || list.length > 0;
  $('mTitle').textContent = `담은 이웃 ${list.length}명`;
  $('members').replaceChildren(...list.map(memberRow));
  $('mMove').replaceChildren(
    h('option', { value: '' }, '그룹 옮기기'),
    ...S.groups.filter((g) => g !== group).map((g) => h('option', { value: 'g:' + g }, g)));
  syncPick();
}
function memberRow(n) {
  const err = feed.get(n.id)?.error;
  const onchange = (e) => {
    if (e.target.checked) picked.add(n.id); else picked.delete(n.id);
    syncPick();
  };
  return h('label', { className: 'mem' },
    h('input', { type: 'checkbox', checked: picked.has(n.id), onchange }),
    h('span', {}, n.name || n.id, h('small', { className: err ? 'err' : '' }, err || (n.name ? n.id : ''))));
}
function syncPick() {
  const n = members().length;
  $('mAll').checked = n > 0 && picked.size === n;
  $('mAll').disabled = !n;
  $('mMove').disabled = $('mDel').disabled = !picked.size;
  $('mDel').textContent = picked.size ? `${picked.size}명 삭제` : '삭제';
}
async function redraw() {
  picked.clear();
  await reloadState();
  renderGroups();
}

// ---------- 내 블로그와 그룹 ----------
// 적은 아이디를 저장한다. 비어 있거나 잘못됐으면 false
async function saveMyId() {
  const id = extractIds($('myId').value)[0];
  if (!id) {
    pageToast('내 블로그 아이디를 먼저 적어주세요.');
    $('myId').focus();
    return false;
  }
  $('myId').value = id;
  if (id !== S.myId) {
    if (!await update('myId', { id })) return false;
    resetOld();
    await redraw();
  }
  return true;
}
$('myForm').onsubmit = async (e) => {
  e.preventDefault();
  if (await saveMyId()) pageToast('내 블로그 아이디를 저장했어요.');
};
$('newGroup').onsubmit = async (e) => {
  e.preventDefault();
  const name = $('gName').value.trim();
  if (!name) return $('gName').focus();
  const r = await update('addGroup', { name });
  if (!r) return;
  $('gName').value = '';
  $('gName').blur();
  group = r.name;
  say('');
  await redraw();
};
$('gDel').onclick = async () => {
  if (!await update('removeGroup', { name: group })) return;
  if (blog === 'g:' + group) blog = '';
  await reloadState();
  group = null;
  openAdd();
};

// ---------- 이웃 담기 ----------
// 글에서 블로그 아이디를 골라낸다
function extractIds(text) {
  const ids = [];
  for (const line of text.split(/[\n,]+/)) {
    const s = line.trim();
    if (/^[\w-]{2,40}$/.test(s)) { ids.push(s); continue; }
    for (const m of s.matchAll(/blogId=([\w-]{2,40})/gi)) ids.push(m[1]);
    for (const m of s.matchAll(/blog\.naver\.com\/([\w-]{2,40})(?![\w.-])/gi)) ids.push(m[1]);
    for (const m of s.matchAll(/([\w-]{2,40})\.blog\.me/gi)) ids.push(m[1]);
  }
  const seen = new Set();
  return ids.filter((x) => !seen.has(x.toLowerCase()) && seen.add(x.toLowerCase()));
}
async function addIds(ids, to = group) {
  const r = await update('addNeighbors', { ids, group: to });
  if (!r) return;
  gathered = true;
  await redraw();
  const notes = [`‘${label(to)}’에 ${r.added}명을 새로 담았어요.`];
  if (r.same) notes.push(`겹친 ${r.same}명은 건너뛰었어요.`);
  if (r.other) notes.push(`${r.other}명은 이미 다른 그룹에 있어요.`);
  say(notes.join(' '));
}
$('addOk').onclick = async () => {
  const ids = extractIds($('addText').value);
  if (!ids.length) return say('블로그 아이디나 주소를 찾지 못했어요.');
  $('addText').value = '';
  await addIds(ids);
};
$('openM').onclick = async () => {
  if (await saveMyId()) Android.pick('https://admin.blog.naver.com/BuddyListManage.naver?blogId=' + S.myId, 'https://m.blog.naver.com/BuddyList.naver?blogId=' + S.myId);
};

// 네이버 화면에서 모은 [주소, 글자, 네이버 그룹] 목록. 메뉴 링크가 섞일 수 있어 담기 전에 고르게 한다
function pickFrom(links) {
  const found = new Map(); // 소문자 아이디 -> { id, name, in: 네이버 그룹 }
  for (const [href, text, from = ''] of links || []) {
    for (const id of extractIds(href)) {
      const key = id.toLowerCase();
      if (key === S.myId.toLowerCase()) continue;
      const name = text.split('\n')[0].trim();
      const old = found.get(key);
      if (!old) { found.set(key, { id, name, in: from }); continue; }
      old.name ||= name;
      old.in ||= from;
    }
  }
  if (!found.size) return say('이 화면에서 이웃을 찾지 못했어요. 로그인했는지, 이웃 목록이 보이는 화면인지 확인하고, PC용과 휴대폰용을 바꿔 보세요.');
  const all = [...found.values()];
  showNaverGroups(all);
  $('pickList').replaceChildren(...all.map((f) => h('label', { className: 'mem', 'data-in': f.in },
    h('input', { type: 'checkbox', value: f.id, checked: true, onchange: syncFound }),
    h('span', {}, f.name || f.id, h('small', {}, [f.name && f.id, f.in].filter(Boolean).join(', '))))));
  showOneGroup();
  $('pickDlg').showModal();
}
// 네이버 그룹이 있으면 하나만 골라 볼 수 있게 한다. 지금 담는 그룹과 이름이 같은 것이 있으면 그것부터 보여준다
function showNaverGroups(all) {
  const count = new Map();
  for (const f of all) if (f.in) count.set(f.in, (count.get(f.in) || 0) + 1);
  $('pickIn').hidden = !count.size;
  $('pickIn').replaceChildren(h('option', { value: '' }, `네이버 그룹 전체 (${all.length}명)`),
    ...[...count].map(([name, n]) => h('option', { value: name }, `${name} (${n}명)`)));
  $('pickIn').value = count.has(group) ? group : '';
}
function showOneGroup() {
  const only = $('pickIn').value;
  for (const row of $('pickList').children) {
    row.hidden = !!only && row.dataset.in !== only;
    row.querySelector('input').checked = !row.hidden;
  }
  syncFound();
}
$('pickIn').onchange = showOneGroup;
const foundBoxes = () => [...$('pickList').querySelectorAll('label:not([hidden]) input')];
function syncFound() {
  const boxes = foundBoxes();
  const n = boxes.filter((b) => b.checked).length;
  $('pickAll').checked = n === boxes.length;
  $('pickOk').disabled = !n;
  $('pickOk').textContent = `${n}명 담기`;
}
$('pickAll').onchange = (e) => {
  for (const b of foundBoxes()) b.checked = e.target.checked;
  syncFound();
};
$('pickNo').onclick = () => $('pickDlg').close();
$('pickOk').onclick = async () => {
  const ids = foundBoxes().filter((b) => b.checked).map((b) => b.value);
  $('pickDlg').close();
  await addIds(ids);
};

// ---------- 담은 이웃 옮기기와 지우기 ----------
$('mAll').onchange = (e) => {
  picked.clear();
  if (e.target.checked) members().forEach((n) => picked.add(n.id));
  renderGroups();
};
$('mMove').onchange = async (e) => {
  if (!e.target.value) return;
  const to = e.target.value.slice(2);
  const ids = [...picked];
  if (!await update('moveNeighbors', { ids, group: to })) return;
  await redraw();
  say(`${ids.length}명을 ‘${to}’ 그룹으로 옮겼어요.`);
};
$('mDel').onclick = async () => {
  const ids = [...picked];
  const from = group;
  if (!await update('removeNeighbors', { ids })) return;
  await redraw();
  say('');
  pageToast(`${ids.length}명을 삭제했어요.`, '취소', () => addIds(ids, from));
};

// ---------- 설정 ----------
$('themes').onchange = (e) => {
  localStorage.setItem('theme', e.target.value);
  applyTheme();
};
// 켤 때 블로그 앱이 있는지 확인하고, 없으면 켜지 않는다
$('appSw').onchange = (e) => {
  if (e.target.checked && !Android.hasBlogApp()) {
    e.target.checked = false;
    if (confirm('네이버 블로그 앱이 설치되어 있지 않아요. 설치 화면을 열까요? 설치한 뒤 다시 켜 주세요.')) Android.installBlogApp();
    return;
  }
  localStorage.setItem('blogApp', e.target.checked ? 'on' : 'off');
  if (e.target.checked) toast('블로그 앱을 확인했어요. 이제 글 편집을 블로그 앱으로 엽니다.');
};
$('replySw').onchange = (e) => {
  localStorage.setItem('replies', e.target.checked ? 'on' : 'off');
  render();
  watchReplies(true);
};
// 앱이 알려주는 네이버 로그인 상태. 아이디를 알아내지 못했으면 id가 비어 있다
function naverAccount(on, id) {
  $('login').hidden = on;
  $('logout').hidden = !on;
  $('naverId').hidden = !on;
  $('naverId').replaceChildren(...(id ? [h('b', {}, id), ' 아이디로 로그인되어 있습니다.'] : ['로그인되어 있습니다.']));
}
$('login').onclick = () => Android.browse('https://nid.naver.com/nidlogin.login?url=' + encodeURIComponent('https://m.blog.naver.com/'), '네이버 로그인');
$('logout').onclick = () => { if (confirm('네이버에서 로그아웃할까요?')) Android.logout(); };
$('allCm').onclick = () => Android.browse('https://admin.blog.naver.com/AdminNaverCommentManageView.naver?blogId=' + S.myId, '전체 댓글 관리');

$('bSave').onclick = () => Android.save(`이웃목록-${new Date().toLocaleDateString('sv-SE')}.json`, JSON.stringify(api.state(), null, 2));
$('bLoad').onclick = () => $('bFile').click();
$('bFile').onchange = async (e) => {
  const file = e.target.files[0];
  if (!file) return;
  try {
    const raw = JSON.parse(await file.text());
    if (S.neighbors.length && !confirm(`지금 담긴 이웃 ${S.neighbors.length}명과 완료 표시를 파일 내용으로 바꿀까요?`)) return;
    await api.restore(raw);
  } catch {
    return pageToast('이웃 목록 파일을 읽지 못했어요.');
  } finally {
    e.target.value = '';
  }
  await startOver();
  pageToast(`이웃 ${S.neighbors.length}명을 불러왔어요.`);
};
$('reset').onclick = async () => {
  if (!confirm(`이웃 ${S.neighbors.length}명과 완료 표시를 모두 지울까요? 되돌릴 수 없으니 필요하면 먼저 백업을 저장하세요.`)) return;
  await api.reset();
  await startOver();
  pageToast('초기화했어요.');
};
// 목록이 통째로 바뀐 뒤 처음부터 다시 보여준다
async function startOver() {
  await reloadState();
  group = null;
  blog = '';
  gathered = false;
  resetOld();
  if ($('addDlg').open) $('addDlg').close(); else loadFeed();
}
