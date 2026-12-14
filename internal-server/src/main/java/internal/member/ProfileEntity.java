package internal.member;

import internal.common.entity.BaseTime;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.util.Objects;

// DB2 원장 회원 정보 이력 (바뀌면 새 줄을 쌓는다)
@Entity
@Table(name = "profile",
        uniqueConstraints = @UniqueConstraint(columnNames = {"member_id", "version"})) // 한 회원에 같은 판 번호는 1줄만, ex)1,1 랑 1,1 같이있으면 X
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ProfileEntity extends BaseTime {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long profileId;                      // 이력 번호

    @ManyToOne(fetch = FetchType.LAZY)           // 회원 1명 : profile 여러 줄
    @JoinColumn(name = "member_id", nullable = false) // FK 컬럼 이름
    private MemberEntity member;                 // 이 정보의 주인

    @Column(nullable = false)
    private int version;                         // 판 번호 (가입 때 1, 바뀔 때마다 +1)

    @Column(nullable = false, length = 20)
    private String phone;                        // 연락처

    @Column(length = 100)
    private String email;                        // 이메일 (선택)

    @Column(nullable = false, length = 200)
    private String address;                      // 주소

    @Column(nullable = false)
    private boolean withdrawn;                   // 탈퇴 여부 (true면 탈퇴한 줄)

    // 모든 칸을 받는 생성자 (밖에서는 못 쓰고, 아래 first 같은 메서드만 쓴다)
    private ProfileEntity(MemberEntity member, int version, String phone, String email, String address, boolean withdrawn) {
        this.member = member;            // 주인 회원
        this.version = version;          // 판 번호
        this.phone = phone;              // 연락처
        this.email = email;              // 이메일 (null 가능)
        this.address = address;          // 주소
        this.withdrawn = withdrawn;      // 탈퇴 여부
    }

    // 가입할 때 만드는 첫 번째 줄 (판 번호 1, 탈퇴 안 함)
    static ProfileEntity first(MemberEntity member, String phone, String email, String address) {
        return new ProfileEntity(member, 1, phone, email, address, false); // 1판, 탈퇴 false로 고정
    }

    // 이 번호를 지금 쓰고 있는 줄인지 (탈퇴한 줄이 아니면 true)
    public boolean isNowUsing() {
        return !withdrawn;               // 탈퇴 안 했으면 아직 쓰는 중
    }

    // 이 줄의 연락처가 이 번호인지 (같으면 true)
    public boolean hasPhone(String phone) {
        return this.phone.equals(phone);  // 저장된 번호와 비교
    }

    // 정보가 바뀔 때 만드는 다음 판 줄 (지금 줄은 그대로 두고 새 줄을 돌려준다)
    ProfileEntity makeNext(String phone, String email, String address) {
        return new ProfileEntity(member, version + 1, phone, email, address, false); // 같은 회원, 판 번호 +1, 탈퇴 안 함
    }

    // 이메일·주소가 지금 줄과 같은지 (둘 다 같으면 true → 새 판을 안 만든다)
    public boolean isSameInfo(String email, String address) {
        return Objects.equals(this.email, email)     // Objects.equals: 둘 다 null이어도 안전하게 비교
                && this.address.equals(address);     // 주소는 항상 있으니 바로 비교
    }
}