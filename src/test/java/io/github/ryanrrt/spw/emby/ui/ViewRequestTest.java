package io.github.ryanrrt.spw.emby.ui;

public final class ViewRequestTest {
    public static void main(String[] args) {
        ViewRequest r = new ViewRequest();
        long t1 = r.begin();
        if (!r.accept(t1)) throw new AssertionError("Current token must be accepted");
        long t2 = r.begin();
        if (r.accept(t1)) throw new AssertionError("Superseded token must be rejected");
        if (!r.accept(t2)) throw new AssertionError("New token must be accepted");
        r.close();
        if (r.accept(t2)) throw new AssertionError("Closed request must reject all tokens");
        System.out.println("PASS ViewRequestTest");
    }
}
