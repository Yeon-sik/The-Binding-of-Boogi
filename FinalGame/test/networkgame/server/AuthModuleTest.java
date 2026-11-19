package networkgame.server;

import java.util.HashSet;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;

import networkgame.server.persistence.MemoryUserStore;
import networkgame.server.persistence.UserStore;

// 메모리 계정 저장소를 사용해 가입, 로그인, 중복 이름과 잘못된 입력의 결과를 확인한다.
public final class AuthModuleTest {
    public static void main(String[] args) throws Exception {
        MemoryUserStore store = new MemoryUserStore();
        AuthService auth = new AuthService(store);
        String password = "테스트|password";
        check(auth.signup("first_user", password), "signup");
        check(!auth.signup("first_user", "different-password"), "duplicate signup");
        check(auth.signup("second_user", password), "second account");
        check(auth.login("first_user", "different-password").isEmpty(), "wrong password");
        check(auth.login("unknown_user", password).isEmpty(), "unknown user");
        String first = auth.login("first_user", password).orElseThrow();
        String second = auth.login("second_user", password).orElseThrow();
        check(!first.equals(second), "different account IDs");
        UserStore.User firstRecord = store.find("first_user").orElseThrow();
        UserStore.User secondRecord = store.find("second_user").orElseThrow();
        check(!firstRecord.passwordHash().equals(secondRecord.passwordHash()), "same password gets different salts");
        check(!firstRecord.passwordHash().contains(password), "store contains a hash");

        try (var threads = Executors.newVirtualThreadPerTaskExecutor()) {
            Callable<Boolean> register = () -> auth.signup("same_user", password);
            var results = new HashSet<Boolean>();
            for (var result : threads.invokeAll(java.util.List.of(register, register))) { results.add(result.get()); }
            check(results.size() == 2, "concurrent duplicate signup admits one account");
        }
        System.out.println("ALL AUTH TESTS PASSED");
    }

    private static void check(boolean result, String scenario) {
        if (!result) { throw new AssertionError(scenario); }
    }
}
