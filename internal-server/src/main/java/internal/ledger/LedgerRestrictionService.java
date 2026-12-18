package internal.ledger;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

@Service
@RequiredArgsConstructor
public class LedgerRestrictionService {
    private static final String FREEZE = "동결";
    private static final String RELEASE = "해제";
    private static final String SYSTEM_REGISTRAR = "00000001";
    private static final String SYSTEM_APPROVER = "00000002";
    private static final String COLUMNS = """
            restriction_id, record_no, account_id, action, case_no, releases_id,
            registered_by, approved_by, created_at
            """;

    private final JdbcTemplate db;
    private final LedgerRepository repository;
    private final Optional<LedgerRequestStore> requestStore;

    public enum Action { FREEZE, RELEASE }

    public record Command(Action action, Long accountId, String caseNo, String requestNo,
                          Long targetRestrictionId, String registeredBy, String approvedBy) {}

    public record Restriction(long restrictionId, String recordNo, long accountId, String action, String caseNo,
                              Long releasesId, String registeredBy, String approvedBy, LocalDateTime appliedAt) {}

    public record Result(Restriction restriction, boolean accountFrozen) {}

    @Transactional(isolation = Isolation.SERIALIZABLE)
    public Result apply(long memberId, String commandId, Command command) {
        validateCommand(commandId, command);
        long accountId = command.accountId();
        repository.lockRestriction(accountId);
        requireOwnedAccount(memberId, accountId);
        // FDS 보류 요청은 DB1에만 있다. 기장된 요청이 있으면 DB2에서도 원본 계좌를 대조한다.
        if (requestStore.isPresent()) {
            var posted = requestStore.get().findByRequestNo(command.requestNo());
            if (posted != null && (posted.getAccountId() != accountId || posted.getMemberId() != memberId
                    || posted.getDepositReference() != null)) throw conflict();
        }

        boolean freeze = command.action() == Action.FREEZE;
        String action = freeze ? FREEZE : RELEASE;
        String registrar = freeze ? SYSTEM_REGISTRAR : command.registeredBy();
        String approver = freeze ? SYSTEM_APPROVER : command.approvedBy();
        Restriction previous = byRecordNo(commandId);
        if (previous != null) {
            if (previous.accountId() != accountId || !command.caseNo().equals(previous.caseNo())
                    || !action.equals(previous.action()) || !Objects.equals(command.targetRestrictionId(), previous.releasesId())
                    || !registrar.equals(previous.registeredBy()) || !approver.equals(previous.approvedBy())) {
                throw conflict();
            }
            return result(previous);
        }

        Long active = activeFreezeId(accountId, command.caseNo());
        if (freeze && active != null) return result(byId(active));
        if (!freeze && !command.targetRestrictionId().equals(active)) throw conflict();

        LocalDateTime recordedAt = LocalDateTime.now(ZoneId.of("Asia/Seoul"));
        if (!freeze && recordedAt.isBefore(byId(active).appliedAt())) throw conflict();
        long id = db.queryForObject("""
                INSERT INTO public.restriction
                    (record_no, account_id, action, case_no, releases_id, registered_by, approved_by, created_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?) RETURNING restriction_id
                """, Long.class, commandId, accountId, action, command.caseNo(),
                command.targetRestrictionId(), registrar, approver, recordedAt);
        return result(byId(id));
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Result read(long memberId, String commandId) {
        if (commandId == null || !commandId.matches("(EX|RL)-[1-9A-Z][0-9A-Z]{0,12}")) throw invalid();
        Restriction restriction = byRecordNo(commandId);
        if (restriction == null) throw notFound();
        requireOwnedAccount(memberId, restriction.accountId());
        return result(restriction);
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Result active(long memberId, long accountId, String caseNo) {
        if (accountId <= 0 || !validCase(caseNo)) throw invalid();
        requireOwnedAccount(memberId, accountId);
        Long id = activeFreezeId(accountId, caseNo);
        if (id == null) throw notFound();
        return result(byId(id));
    }

    private void validateCommand(String id, Command command) {
        if (command == null || command.action() == null || command.accountId() == null || command.accountId() <= 0
                || !validCase(command.caseNo()) || command.requestNo() == null
                || command.requestNo().isBlank() || command.requestNo().length() > 30) throw invalid();
        if (command.action() == Action.FREEZE) {
            if (id == null || !id.matches("EX-[1-9A-Z][0-9A-Z]{0,12}") || command.targetRestrictionId() != null
                    || command.registeredBy() != null || command.approvedBy() != null) throw invalid();
        } else if (id == null || !id.matches("RL-[1-9A-Z][0-9A-Z]{0,12}") || command.targetRestrictionId() == null
                || command.targetRestrictionId() <= 0 || !validStaff(command.registeredBy())
                || !validStaff(command.approvedBy()) || command.registeredBy().equals(command.approvedBy())) {
            throw invalid();
        }
    }

    private boolean validCase(String number) {
        return number != null && number.matches("[A-Za-z0-9-]{1,20}");
    }

    private boolean validStaff(String number) {
        return number != null && !number.isBlank() && number.length() <= 20
                && !SYSTEM_REGISTRAR.equals(number) && !SYSTEM_APPROVER.equals(number);
    }

    private void requireOwnedAccount(long memberId, long accountId) {
        if (!repository.ownsAccount(accountId, memberId)) throw notFound();
    }

    private Long activeFreezeId(long accountId, String caseNo) {
        List<Long> active = repository.activeFreezes(accountId, caseNo);
        if (active.size() > 1) throw conflict();
        return active.isEmpty() ? null : active.get(0);
    }

    private Restriction byRecordNo(String recordNo) {
        return find("record_no = ?", recordNo);
    }

    private Restriction byId(long id) {
        Restriction restriction = find("restriction_id = ?", id);
        if (restriction == null) throw notFound();
        return restriction;
    }

    private Restriction find(String where, Object key) {
        return db.query("SELECT " + COLUMNS + " FROM public.restriction WHERE " + where, (row, index) ->
                new Restriction(row.getLong(1), row.getString(2), row.getLong(3), row.getString(4),
                        row.getString(5), row.getObject(6, Long.class), row.getString(7), row.getString(8),
                        row.getObject(9, LocalDateTime.class)), key).stream().findFirst().orElse(null);
    }

    private Result result(Restriction restriction) {
        return new Result(restriction, repository.hasUnreleasedFreeze(restriction.accountId()));
    }

    private LedgerException invalid() { return new LedgerException(LedgerErrorCode.INVALID_INPUT); }
    private LedgerException conflict() { return new LedgerException(LedgerErrorCode.REQUEST_CONFLICT); }
    private LedgerException notFound() { return new LedgerException(LedgerErrorCode.NOT_FOUND); }
}
