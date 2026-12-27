package credit.workflow;

/** Only allowlisted codes reach a client; SQL text and causes never do. */
public final class WorkflowFailure extends RuntimeException {
    private final String code;
    private final int status;
    public WorkflowFailure(String code,int status) { super("요청을 처리할 수 없습니다. 상태와 입력을 확인하세요."); this.code=code; this.status=status; }
    public String code() { return code; }
    public int status() { return status; }
}
