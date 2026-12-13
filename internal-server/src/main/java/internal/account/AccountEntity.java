package internal.account;

import internal.common.entity.BaseTime;
import internal.member.MemberEntity;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

// DB2 원장 계좌 (한 번 만들면 바꾸지 않는다, setter 없음)
@Entity
@Table(name = "account")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class AccountEntity extends BaseTime {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long accountId;                                // 계좌 ID

    @Column(nullable = false, unique = true, length = 20)
    private String accountNo;                              // 계좌번호 (예 110-123-456789)

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "member_id", nullable = false)      // FK 컬럼 이름
    private MemberEntity member;                           // 계좌 주인

    @Column(nullable = false)
    private String passwordHash;

    @Column(unique = true, length = 36)
    private String requestId;                              // 개설 요청 번호 (UUID 36글자, 같은 요청으로 두 번 못 만들게)

    // 새 계좌 만들기 (만든 뒤에는 바꾸지 않는다)
    public AccountEntity(String accountNo, MemberEntity member, String passwordHash, String requestId) {
        this.accountNo = accountNo;          // 계좌번호
        this.member = member;                // 계좌 주인
        this.passwordHash = passwordHash;    // 계좌 비밀번호 해시
        this.requestId = requestId;          // 개설 요청 번호
    }
}
