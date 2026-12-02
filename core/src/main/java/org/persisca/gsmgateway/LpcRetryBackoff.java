package org.persisca.gsmgateway;

/** Bound persistent accept/bind failures without spinning. */
final class LpcRetryBackoff {
    private int failures;
    long next(){int n=Math.min(failures++,5);if(failures>5)failures=5;return Math.min(30000L,1000L<<n);}
    void reset(){failures=0;}
}
