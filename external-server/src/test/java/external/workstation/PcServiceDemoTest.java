package external.workstation;

import external.auth.DemoAccount;
import external.common.exception.BusinessException;
import external.employee.EmployeeEntity;
import external.employee.EmployeeRepository;
import external.employee.RoleEntity;
import external.employee.RoleRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

// 체험 계정 팀장은 PC 목록만 보고, 등록·해지는 못 하는지
class PcServiceDemoTest {

    private WorkstationRepository workstationRepository;
    private PcCertMaker pcCertMaker;
    private WorkstationSaver workstationSaver;
    private EmployeeRepository employeeRepository;
    private PcService pcService;

    @BeforeEach
    void setUp() {
        workstationRepository = mock(WorkstationRepository.class);
        pcCertMaker = mock(PcCertMaker.class);
        workstationSaver = mock(WorkstationSaver.class);
        employeeRepository = mock(EmployeeRepository.class);
        RoleRepository roleRepository = mock(RoleRepository.class);
        RoleEntity leader = mock(RoleEntity.class);
        when(leader.isLeader()).thenReturn(true);
        when(roleRepository.findNowRole(any(), any(LocalDateTime.class))).thenReturn(Optional.of(leader));   // 모두 팀장
        직원(7L, "DEMO011");
        직원(8L, "E1011");
        DemoAccount demo = new DemoAccount("DEMO001,DEMO011", LocalDateTime.now().minusMinutes(1).withNano(0).toString());   // 끝난 뒤에도 막혀야 함
        pcService = new PcService(workstationRepository, roleRepository, pcCertMaker, mock(PcCertReader.class),
                workstationSaver, employeeRepository, demo);
    }

    private void 직원(Long id, String no) {
        EmployeeEntity employee = mock(EmployeeEntity.class);
        when(employee.getEmployeeNo()).thenReturn(no);
        when(employeeRepository.findById(eq(id))).thenReturn(Optional.of(employee));
    }

    @Test
    void 체험_계정은_PC를_해지하지_못한다() {
        assertThatThrownBy(() -> pcService.stop(7L, "BANK-PC-001"))
                .isInstanceOf(BusinessException.class)
                .hasMessage(WorkstationErrorCode.DEMO_BLOCKED.getMessage());
        verifyNoInteractions(workstationRepository);
    }

    @Test
    void 체험_계정은_PC를_등록하지_못한다() {
        assertThatThrownBy(() -> pcService.makePc(7L, "BANK-PC-099"))
                .isInstanceOf(BusinessException.class)
                .hasMessage(WorkstationErrorCode.DEMO_BLOCKED.getMessage());
        verifyNoInteractions(pcCertMaker, workstationSaver);
    }

    @Test
    void 체험_계정도_PC_목록은_볼_수_있다() {
        when(workstationRepository.findAllByOrderByDeviceName()).thenReturn(List.of());
        assertThat(pcService.findAll(7L)).isEmpty();
    }

    @Test
    void 일반_팀장은_그대로_해지할_수_있다() {
        WorkstationEntity pc = mock(WorkstationEntity.class);
        when(pc.isOn()).thenReturn(true);
        when(workstationRepository.findByDeviceName("BANK-PC-001")).thenReturn(Optional.of(pc));
        pcService.stop(8L, "BANK-PC-001");
        verify(pc).stop();
    }
}
