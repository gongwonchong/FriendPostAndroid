// 네이버의 이웃 목록 화면 안에서 실행해 [주소, 글자, 네이버 그룹]을 모은다. MainActivity의 '이 화면의 이웃 담기'가 쓴다
(() => {
  const out = [];
  const clean = (s) => (s || '').replace(/\s+/g, ' ').trim().slice(0, 100);
  const cellText = (cell) => {
    const select = cell.querySelector('select');
    return clean(select ? select.selectedOptions[0]?.text : cell.innerText);
  };
  // 표에서 '그룹' 칸을 찾는다. 제목 칸이 없으면 그룹 고르기 목록에 있는 이름과 같은 칸을 그룹으로 본다
  function groupOf(a, doc) {
    const own = a.closest('td,th');
    const row = own?.closest('tr');
    if (!row || a.closest('th')) return '';
    const isHead = (th) => /그룹/.test(th.textContent);
    const head = [...row.closest('table').querySelectorAll('th')].find(isHead) || [...doc.querySelectorAll('th')].find(isHead);
    const cell = head && row.cells[head.cellIndex];
    if (cell && cell !== own) return cellText(cell);
    const names = new Set([...doc.querySelectorAll('select option')].map((o) => clean(o.text)));
    const same = [...row.cells].find((c) => c !== own && names.has(clean(c.innerText)));
    return same ? cellText(same) : '';
  }
  (function walk(doc) {
    for (const a of doc.querySelectorAll('a[href]')) out.push([a.href, (a.innerText || '').trim().slice(0, 200), groupOf(a, doc)]);
    for (const f of doc.querySelectorAll('iframe,frame')) {
      try { if (f.contentDocument) walk(f.contentDocument); } catch { /* 다른 사이트의 화면은 볼 수 없다 */ }
    }
  })(document);
  return out.slice(0, 5000);
})()
