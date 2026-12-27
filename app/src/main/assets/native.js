// 웹에서 IIS가 받아 주던 네이버 주소(naver/...)를 앱이 대신 받게 한다. data.js는 고치지 않고 그대로 쓴다
const naverWaiting = new Map();
let naverId = 0;
const webFetch = window.fetch.bind(window);
window.fetch = (url, options = {}) => {
  if (!String(url).startsWith('naver/')) return webFetch(url, options);
  return new Promise((ok, fail) => {
    const id = ++naverId;
    naverWaiting.set(id, { ok, fail });
    options.signal?.addEventListener('abort', () => { if (naverWaiting.delete(id)) fail(options.signal.reason); });
    Android.get(id, url);
  });
};
// 앱이 받은 결과를 돌려준다. status가 0이면 연결하지 못한 것이다
function naverReply(id, status, text) {
  const w = naverWaiting.get(id);
  if (!naverWaiting.delete(id)) return;
  if (!status) w.fail(new TypeError('network'));
  else w.ok({ ok: status === 200, status, text: async () => text, json: async () => JSON.parse(text) });
}
