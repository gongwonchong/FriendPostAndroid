# 이웃 새 글 (Android)

네이버 블로그에서 고른 서로이웃 그룹의 새 글과 내 블로그 글을 모아 보고, 앱 안에서 공감과 댓글까지 하는 개인용 어플입니다. PC용 웹 [FriendPost](https://github.com/gongwonchong/FriendPost)와 같은 일을 하며, IIS나 서버가 필요 없습니다.

## 설치

Android 8.0 이상이 필요합니다. APK 파일을 휴대폰에서 열고, 물으면 **출처를 알 수 없는 앱 설치**를 허용합니다. 화면이 제대로 나오지 않으면 Play 스토어에서 **Android System WebView**를 업데이트하세요.

## 처음 사용하기

1. **이웃 관리**에서 내 블로그 아이디를 저장하고 그룹을 만듭니다.
2. **모바일 목록 열기**(또는 **PC 관리 열기**)로 네이버 이웃 목록을 엽니다. 처음에는 네이버에 로그인합니다.
3. 화면 아래의 **이 화면의 이웃 담기**를 누르고, 담을 이웃만 골라 담습니다. 메뉴 링크가 섞여 나오면 체크를 풉니다.

PC에서 쓰던 목록은 FriendPost의 **저장소 관리 → 백업 저장**으로 만든 파일을 휴대폰으로 옮긴 뒤, 어플의 **설정 → 백업 불러오기**로 가져옵니다. 휴대폰과 PC의 목록은 자동으로 맞춰지지 않습니다.

## 글 보기

글을 고르면 네이버 화면이 열립니다. 아래의 **글**과 **댓글**로 오가고, **완료**나 **넘기기**를 누르면 다음 글로 넘어갑니다. 쓰던 댓글은 다른 글을 열기 전까지 남아 있습니다.

## 저장되는 것

- 이웃 목록과 완료 표시, 네이버 로그인은 이 휴대폰의 앱 안에만 저장됩니다. 앱을 지우면 함께 지워지므로 먼저 백업을 저장하세요.
- 비밀번호는 네이버 화면에서만 입력하고, 앱은 저장하지 않습니다.

## 빌드

JDK 17 이상, Gradle 8.9 이상, Android SDK 35가 필요합니다. Android Studio로 열거나 아래처럼 빌드합니다.

```bash
gradle assembleRelease
```

서명하려면 이 폴더에 `keystore.properties`를 둡니다. 없으면 서명하지 않은 APK가 만들어집니다. 새 버전을 덮어 설치하려면 늘 같은 열쇠로 서명하고 `app/build.gradle`의 `versionCode`를 올려야 합니다. 열쇠 파일과 비밀번호는 저장소에 올리지 마세요.

```properties
storeFile=friendpost.keystore
storePassword=...
keyAlias=friendpost
keyPassword=...
```

## 구성

- `app/src/main/java/.../MainActivity.java`: 피드 화면과 그 위에 겹쳐 여는 네이버 화면
- `app/src/main/java/.../Naver.java`: 네이버 주소 세 개(RSS, 글 목록, 댓글 수) 받기
- `app/src/main/assets`: 피드 화면
  - `data.js`, `common.js`, `feed.js`, `main.js`: FriendPost의 `public`에서 그대로 가져온 파일. 고칠 때는 FriendPost에서 고친 뒤 다시 복사합니다
  - `native.js`: 네이버 받기를 IIS 대신 앱에 맡기는 연결
  - `post.js`, `settings.js`, `index.html`, `phone.css`: 휴대폰용 화면

## 한계

- 서로이웃에게만 공개한 글과 RSS를 끈 블로그의 글은 모을 수 없습니다.
- 오래된 글과 댓글 수는 공식 API가 아닌 주소에서 받으므로 네이버가 바꾸면 안 될 수 있습니다.
- 새 글 알림은 없습니다. 앱을 열거나 새로고침할 때 확인합니다.
