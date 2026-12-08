package external.market.model.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/*
    텔레그램 공개 채널 ( market.channel )

    텔레그램 수집이 글을 읽어 올 공개 채널 ( 관리 화면 T6 에서 보고 , 수집을 켜고 끈다 )
    예 ) 1 | [채널 A] | true
    같은 채널 주소는 한 줄만 ( 표의 unique 제약 이름을 DDL 과 똑같이 적는다 )
    DDL 에 created_at 이 없어서 BaseTime 을 받지 않는다
    화면에서 바꾸는 칸은 수집 여부뿐이라 setter 는 active 에만 둔다
*/

@Entity
@Table (name = "channel" , schema = "market" ,
        uniqueConstraints = @UniqueConstraint (name = "uq_channel_handle" , columnNames = { "handle" }))
@Getter @NoArgsConstructor @AllArgsConstructor @Builder
public class ChannelEntity {

    @Id
    @GeneratedValue (strategy = GenerationType.IDENTITY)
    private Long channelId;                 // 채널 번호

    @Column (nullable = false , length = 100)
    private String handle;                  // 공개 채널 주소

    @Setter
    @Column (nullable = false)
    private boolean active;                 // 수집 여부 : true 수집 , false 수집 안 함

}
