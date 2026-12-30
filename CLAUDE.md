# 코드 작성 규칙

이 저장소의 코드와 학습 위키 문서(`D:\WIKI\브루노송\개발위키\11 AI\Spring AI`)에 싣는 코드에 모두 적용한다.

## 짧은 코드보다 위에서 아래로 읽히는 코드

한 문장에 여러 일을 몰아넣지 않고 풀어서 쓴다. 읽는 사람이 멈춰서 머릿속으로 풀어야 하는 코드는 쓰지 않는다.

나쁜 예: 객체 생성, 람다, `? :`, 스트림, 또 람다가 한 문장에 겹쳐 있다. `true`가 무슨 뜻인지도 안 보인다.

```java
return new Check(true, run -> run.requests().isEmpty() ? null
        : "신청이 생겼다: " + run.requests().stream().map(r -> r.orderId() + " 사유=" + r.reason()).toList());
```

좋은 예: `if`로 나누고, 스트림 결과는 이름 있는 변수에 담고, `true`는 뜻이 보이는 메서드 이름으로 바꾼다.

```java
return mustNot(run -> {
    if (run.requests().isEmpty()) {
        return null;
    }
    List<String> opened = run.requests().stream()
            .map(request -> request.orderId() + " 사유=" + request.reason())
            .toList();
    return "신청이 생겼다: " + opened;
});
```

- `? :`는 `"gemini".equals(model) ? gemini : ollama`처럼 양쪽이 단순한 값일 때만 쓴다. 겹쳐 쓰거나, 안에 스트림·람다·긴 문자열 조립을 넣지 않는다. 그럴 때는 `if`를 쓴다.
- 한 문장 안에서 람다 속에 또 람다나 스트림을 넣지 않는다. 변수에 담아 문장을 나누거나, 이름 있는 메서드로 뺀다.
- 스트림은 한 줄에 한 단계씩 쓴다. 로그나 메서드 인자 안에 스트림을 넣지 않고, 먼저 변수에 담는다.
- `if`, `for`는 본문이 한 줄이어도 중괄호를 쓰고 줄을 바꾼다.
- 뜻을 알 수 없는 `true`/`false` 인자는 이름 있는 메서드나 변수로 뜻을 드러낸다.
- 변수 이름은 `o`, `r`, `s` 대신 `order`, `request`, `scenario`처럼 쓴다.
- 칸이 많은 레코드는 한 줄에 한 칸씩 쓴다.
- 이미 단순한 한 줄은 일부러 늘리지 않는다.
