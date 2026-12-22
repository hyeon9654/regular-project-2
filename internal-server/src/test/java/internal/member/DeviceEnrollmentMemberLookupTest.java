package internal.member;

import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class DeviceEnrollmentMemberLookupTest {
    private static final String PHONE = "01000000000";
    private final ProfileRepository profiles = mock(ProfileRepository.class);
    private final MemberService service = new MemberService(
            mock(MemberRepository.class), profiles, mock(MemberNoMaker.class));

    @Test
    void returnsOnlyTheOwnerOfTheCurrentlyActiveNumber() {
        var latest = currentProfile();
        when(latest.hasPhone(PHONE)).thenReturn(true);
        when(latest.isNowUsing()).thenReturn(true);
        assertEquals(7L, service.findDeviceEnrollmentMember(PHONE));
    }

    @Test
    void oldNumbersAndWithdrawnProfilesCannotEnroll() {
        var latest = currentProfile();
        when(latest.isNowUsing()).thenReturn(true);
        assertNull(service.findDeviceEnrollmentMember(PHONE));
        when(latest.hasPhone(PHONE)).thenReturn(true);
        when(latest.isNowUsing()).thenReturn(false);
        assertNull(service.findDeviceEnrollmentMember(PHONE));
    }

    private ProfileEntity currentProfile() {
        var member = mock(MemberEntity.class);
        when(member.getMemberId()).thenReturn(7L);
        var old = mock(ProfileEntity.class);
        when(old.getMember()).thenReturn(member);
        when(profiles.findFirstByPhoneOrderByProfileIdDesc(PHONE)).thenReturn(Optional.of(old));
        var latest = mock(ProfileEntity.class);
        when(profiles.findFirstByMemberOrderByVersionDesc(member)).thenReturn(Optional.of(latest));
        return latest;
    }
}
