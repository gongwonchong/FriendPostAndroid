// 고른 글을 앱의 네이버 화면(글, 댓글)으로 연다
let current = null; // 네이버 화면에 열려 있는 글

function select(p) {
  current = p;
  if (p) {
    Android.openPost(JSON.stringify({
      title: p.title,
      url: `https://m.blog.naver.com/PostView.naver?blogId=${p.blogId}&logNo=${p.logNo}`,
      commentUrl: `https://m.blog.naver.com/CommentList.naver?blogId=${p.blogId}&logNo=${p.logNo}`,
      // 편집기 주소를 바로 열면 편집기가 나오지 않는다고 해서 웹과 같이 블로그 주소를 거친다
      editUrl: `https://blog.naver.com/${p.blogId}?Redirect=Update&logNo=${p.logNo}`,
      blogId: p.blogId,
      logNo: p.logNo,
      blogApp: localStorage.getItem('blogApp') === 'on', // 설정의 '블로그 앱으로 편집'
      mine: mine(),
      status: status(p),
    }));
  } else {
    Android.closePost();
  }
  render();
}

// ---------- 앱이 부르는 함수 ----------
// 네이버 화면 아래의 완료, 넘기기, 남음으로 버튼
function panelMark(st) {
  if (current) mark(current, st);
}
function panelClosed() {
  const was = current;
  current = null;
  render();
  if ($('addDlg').open && !$('sBox').hidden) Android.account(); // 로그인하고 돌아왔을 수 있다
  if (was && leftOf(was)) { // 댓글 화면에서 답글을 달았을 수 있으니 바로 다시 확인한다
    replyMemo[was.key].at = 0;
    watchReplies();
  }
}
// 휴대폰의 뒤로 가기. 여기서 닫을 것이 없으면 false를 돌려주고 앱이 뒤로 간다
function goBack() {
  const open = [$('pickDlg'), $('addDlg')].find((d) => d.open);
  open?.close();
  return !!open;
}

// 네이버 화면이 열려 있으면 알림이 그 뒤에 가려지므로 앱이 대신 보여준다
let noticeFn = null;
const webToast = toast;
// 창이 열려 있으면 알림이 창 뒤에 가려지므로 맨 위 창 안에 넣어 보여준다
function pageToast(...args) {
  const top = [$('pickDlg'), $('addDlg')].find((d) => d.open) || document.body;
  top.append($('toast'));
  webToast(...args);
}
toast = (msg, label, fn) => {
  if (!current) return pageToast(msg, label, fn);
  noticeFn = fn;
  Android.notice(msg, label || '');
};
function noticeAction() {
  noticeFn?.();
}

// 로그인과 계정은 MSSQL을 쓰는 웹에만 있다
const me = {};
const loadMe = async () => {};
