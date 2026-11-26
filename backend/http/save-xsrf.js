// 응답의 Set-Cookie 에 XSRF-TOKEN 이 있으면 그 값을 {{xsrf}} 변수에 저장한다.
// 데이터를 바꾸는 요청(POST 등)은 이 값을 X-XSRF-TOKEN 헤더로 보내야 한다.
const cookies = response.headers.valuesOf("Set-Cookie") || [];
for (const cookie of cookies) {
    if (cookie.startsWith("XSRF-TOKEN=")) {
        client.global.set("xsrf", cookie.split(";")[0].substring("XSRF-TOKEN=".length));
    }
}
client.log("HTTP " + response.status);
