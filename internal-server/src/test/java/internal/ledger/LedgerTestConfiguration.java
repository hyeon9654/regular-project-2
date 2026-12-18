package internal.ledger;

import internal.InternalApplication;
import org.springframework.boot.autoconfigure.AutoConfigurationPackage;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.context.annotation.Import;
import org.springframework.data.jpa.repository.config.EnableJpaAuditing;

// ===== 기존 코드 =====
// 비웹 테스트와 로컬 웹 서버 모두 InternalApplication을 시작점으로 사용했다.
// ===== 변경 이유 =====
// 두 테스트는 실제 원장 Bean을 공유하지만 운영 mTLS 설정은 일반 실행에서 로딩해야 한다.
// ===== 변경된 코드 =====
// @SpringBootTest는 시작점이 모두 @TestConfiguration이면 운영 진입점을 찾아 추가한다.
// 이 클래스는 직접 지정할 때만 아래의 자동 구성과 Bean 등록을 사용한다.
// 새로운 개념: @EnableAutoConfiguration은 의존성을 보고 JDBC와 JPA 같은 기본 설정을 등록한다.
@EnableAutoConfiguration
// 새로운 개념: @AutoConfigurationPackage는 Entity와 JPA 저장소를 찾을 루트 패키지를 알려 준다.
// InternalApplication을 패키지 위치를 알려 주는 기준으로 사용한다.
@AutoConfigurationPackage(basePackageClasses = InternalApplication.class)
@EnableJpaAuditing
// 새로운 개념: @Import는 두 테스트가 함께 사용하는 실제 원장 Bean을 지정해 등록한다.
@Import({LedgerService.class, LedgerRepository.class, LedgerAccountAuthentication.class, LedgerRestrictionService.class})
class LedgerTestConfiguration {
}
