package external.market.model.entity;

import java.time.LocalDateTime;

import external.common.entity.BaseTime;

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

/*
    원문 ( market.message )

    텔레그램 공개 채널 글 한 개가 한 줄이다 ( 본문은 글자만 , 사진과 조회수는 넣지 않는다 )
    예 ) 1 | 1 | 1 | A/20411 | 반도체 장비 수출 통제 ... | 2026-11-26 05:42 | 2026-11-26 07:00:50
    같은 글은 한 줄만 ( source_key = 채널주소/글번호 , 표의 unique 제약 이름을 DDL 과 똑같이 적는다 )
    created_at ( 수집 일시 ) 은 BaseTime 이 채운다
*/

@Entity
@Table (name = "message" , schema = "market" ,
        uniqueConstraints = @UniqueConstraint (name = "uq_message_source_key" , columnNames = { "source_key" }))
@Getter @NoArgsConstructor @AllArgsConstructor @Builder
public class MessageEntity extends BaseTime {

    @Id
    @GeneratedValue (strategy = GenerationType.IDENTITY)
    private Long messageId;                 // 원문 번호

    @Column (nullable = false)
    private Long channelId;                 // 채널 번호 ( 팀 엔티티처럼 번호로만 둔다 )

    @Column (nullable = false)
    private Long runId;                     // 회차 번호 ( 이 글을 처음 모은 run )

    @Column (nullable = false , length = 100)
    private String sourceKey;               // 원본 글 키 : 채널주소/글번호

    @Column (nullable = false , columnDefinition = "text")
    private String body;                    // 본문 ( 글자만 , 길이 제한이 없는 text 칸 )

    @Column (nullable = false)
    private LocalDateTime postedAt;         // 게시 시각 ( 한국 )

}
