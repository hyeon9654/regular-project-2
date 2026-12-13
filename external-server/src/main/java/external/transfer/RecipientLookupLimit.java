package external.transfer;

import external.common.exception.BusinessException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;
import java.time.*;
import java.util.List;

/** Approved temporary isolated-test policy; no connection to PIN/password failure counters. */
@Component
public class RecipientLookupLimit {
    private final StringRedisTemplate redis;
    private final int minute,day;
    private static final DefaultRedisScript<Long> LIMIT=new DefaultRedisScript<>("""
        if tonumber(redis.call('GET',KEYS[1]) or '0') >= tonumber(ARGV[1]) or
           tonumber(redis.call('GET',KEYS[2]) or '0') >= tonumber(ARGV[2]) then return 0 end
        if redis.call('INCR',KEYS[1]) == 1 then redis.call('EXPIRE',KEYS[1],61) end
        if redis.call('INCR',KEYS[2]) == 1 then redis.call('EXPIRE',KEYS[2],ARGV[3]) end
        return 1
        """,Long.class);
    public RecipientLookupLimit(StringRedisTemplate redis,
            @Value("${fink.recipient.lookup.per-minute:10}") int minute,
            @Value("${fink.recipient.lookup.per-day:100}") int day) {
        if(minute<1 || day<1) throw new IllegalArgumentException("Invalid recipient lookup policy");
        this.redis=redis; this.minute=minute; this.day=day;
    }
    public void check(Long member) {
        ZonedDateTime now=ZonedDateTime.now(ZoneId.of("Asia/Seoul"));
        String prefix="fink:recipient-lookup:{"+member+"}:";
        Long allowed;
        try {
            allowed=redis.execute(LIMIT,List.of(prefix+"minute:"+now.toEpochSecond()/60,prefix+"day:"+now.toLocalDate()),
                Integer.toString(minute),Integer.toString(day),Long.toString(Duration.between(now,now.toLocalDate().plusDays(1).atStartOfDay(now.getZone())).toSeconds()+1));
        } catch(RuntimeException error) { throw new BusinessException(TransferErrorCode.RECIPIENT_UNAVAILABLE); }
        if(Long.valueOf(0).equals(allowed)) throw new BusinessException(TransferErrorCode.RECIPIENT_LOOKUP_LIMIT);
        if(!Long.valueOf(1).equals(allowed)) throw new BusinessException(TransferErrorCode.RECIPIENT_UNAVAILABLE);
    }
}
