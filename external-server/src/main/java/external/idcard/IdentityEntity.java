package external.idcard;

import external.common.entity.BaseTime;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

// 본인 확인 결과 (무엇으로 확인하고 어느 계좌를 열었는지, 주민번호와 셀카는 없음)
@Entity
@Table(name = "identity")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
class IdentityEntity extends BaseTime {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long identityId;                     // 본인 확인 번호

    @Column(nullable = false)
    private Long memberId;                       // 회원 번호 (DB2 값, 숫자로만)

    @Column(nullable = false, unique = true, length = 36)
    private String cardId;                       // 신분증 사진 번호 (UUID 36글자, 사진 한 장에 한 줄만)

    @Enumerated(EnumType.STRING)                 // 순서 숫자(0, 1) 대신 글자(RESIDENT / DRIVER)로 저장
    @Column(nullable = false, length = 10)
    private IdType idType;                       // 신분증 종류

    @Column(nullable = false)
    private float faceScore;                     // 얼굴 닮은 점수 (0~100)

    private Long accountId;                      // 개설한 계좌 ID (계좌를 열기 전에는 비어 있음)

    @Column(length = 300)
    private String photoKey;                     // 가린 신분증 사본의 S3 위치 (S3를 붙이기 전에는 비어 있음)

    // 새 본인 확인 결과 (계좌 ID는 계좌가 생긴 뒤에 적음)
    IdentityEntity(ReadyCopy copy, String photoKey) {
        this.memberId = copy.memberId();         // 회원 번호
        this.cardId = copy.card().cardId();      // 신분증 사진 번호
        this.idType = copy.card().idType();      // 신분증 종류
        this.faceScore = copy.faceScore();       // 얼굴 점수
        this.photoKey = photoKey;                // S3 안의 위치
    }

    // 개설한 계좌 ID 적기
    void addAccountId(Long accountId) {
        this.accountId = accountId;
    }
}