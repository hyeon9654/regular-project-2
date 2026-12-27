package external.auth;

import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;

// 완료 조건 1: 체험 계정 판정
class DemoAccountTest {

    private static String future() {
        return LocalDateTime.now().plusDays(1).withNano(0).toString();
    }

    private static String past() {
        return LocalDateTime.now().minusMinutes(1).withNano(0).toString();
    }

    @Test
    void 설정한_사번이고_끝나는_시각_전이면_체험_계정이다() {
        DemoAccount demo = new DemoAccount("DEMO001", future());
        assertThat(demo.isDemo("DEMO001")).isTrue();
    }

    @Test
    void 설정_값_앞뒤에_빈칸이_있어도_체험_계정으로_본다() {
        DemoAccount demo = new DemoAccount("  DEMO001 ", " " + future() + " ");
        assertThat(demo.isDemo("DEMO001")).isTrue();
    }

    @Test
    void 다른_사번이면_체험_계정이_아니다() {
        DemoAccount demo = new DemoAccount("DEMO001", future());
        assertThat(demo.isDemo("E1001")).isFalse();
        assertThat(demo.isDemo(null)).isFalse();
    }

    @Test
    void 끝나는_시각이_지나면_체험_계정이_아니다() {
        DemoAccount demo = new DemoAccount("DEMO001", past());
        assertThat(demo.isDemo("DEMO001")).isFalse();
    }

    @Test
    void 사번_설정이_비어_있으면_체험_계정이_없다() {
        DemoAccount demo = new DemoAccount("", future());
        assertThat(demo.isDemo("")).isFalse();
        assertThat(demo.isDemo("DEMO001")).isFalse();

        DemoAccount blank = new DemoAccount("   ", future());
        assertThat(blank.isDemo("")).isFalse();
        assertThat(blank.isDemo("   ")).isFalse();
    }

    @Test
    void 끝나는_시각_설정이_비어_있으면_체험_계정이_없다() {
        DemoAccount demo = new DemoAccount("DEMO001", "");
        assertThat(demo.isDemo("DEMO001")).isFalse();

        DemoAccount blank = new DemoAccount("DEMO001", "   ");
        assertThat(blank.isDemo("DEMO001")).isFalse();
    }

    @Test
    void 사번을_쉼표로_적으면_모두_체험_계정이다() {
        DemoAccount demo = new DemoAccount("DEMO001 , DEMO002,", future());
        assertThat(demo.isDemo("DEMO001")).isTrue();
        assertThat(demo.isDemo("DEMO002")).isTrue();
        assertThat(demo.isDemo("DEMO001 , DEMO002,")).isFalse();
        assertThat(demo.isDemo("")).isFalse();
        assertThat(demo.isDemo("E1001")).isFalse();
    }

    @Test
    void 끝나는_시각이_지나도_설정에_적힌_사번인지는_알_수_있다() {
        DemoAccount demo = new DemoAccount("DEMO001,DEMO002", past());
        assertThat(demo.isDemo("DEMO002")).isFalse();
        assertThat(demo.isListed("DEMO002")).isTrue();
        assertThat(demo.isListed("E1001")).isFalse();
        assertThat(demo.isListed(null)).isFalse();
    }
}
