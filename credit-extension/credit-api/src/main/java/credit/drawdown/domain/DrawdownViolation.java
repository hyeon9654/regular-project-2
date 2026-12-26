package credit.drawdown.domain;

/** Safe domain error only; raw JDBC messages and causes are never exposed. */
public final class DrawdownViolation extends RuntimeException {
    private final DrawdownError error;
    public DrawdownViolation(DrawdownError error) { super(error.message()); this.error=error; }
    public String code() { return error.name(); }
    public DrawdownError error() { return error; }
}
