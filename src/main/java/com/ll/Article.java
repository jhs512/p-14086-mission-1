package com.ll;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.*;

import java.time.LocalDateTime;
import java.util.Objects;

/**
 * 데이터베이스의 게시글(Article)을 나타내는 엔티티 클래스.
 *
 * <p>{@link Sql#selectRow(Class)} 및 {@link Sql#selectRows(Class)} 메서드와 연동되어
 * Jackson을 이용한 자동 객체 매핑(ORM)을 지원함.
 *
 * <p>사용 예시:
 * <pre>{@code
 * Article article = db.genSql()
 * .append("SELECT * FROM article WHERE id = ?", 1)
 * .selectRow(Article.class);
 *
 * List<Article> articles = db.genSql()
 * .append("SELECT * FROM article WHERE isBlind = ?", false)
 * .selectRows(Article.class);
 * }</pre>
 */
@Getter
@Setter
@ToString
@Builder
@NoArgsConstructor
@AllArgsConstructor
@EqualsAndHashCode(of = "id")
public class Article {
    /**
     * 기본 키 (자동 증가).
     */
    private Long id;

    /**
     * 게시글 생성 일시.
     */
    private LocalDateTime createdDate;

    /**
     * 게시글 마지막 수정 일시.
     */
    private LocalDateTime modifiedDate;

    /**
     * 게시글 제목.
     */
    private String title;

    /**
     * 게시글 본문 내용.
     */
    private String body;

    /**
     * 게시글 블라인드(비공개) 처리 여부.
     * Lombok의 boolean Getter 명명 규칙(isBlind vs getBlind) 호환을 위해 {@code @JsonProperty} 사용.
     */
    @JsonProperty("isBlind")
    private boolean isBlind;

    /**
     * 게시글 노출 가능 여부 확인 (블라인드 처리되지 않음).
     */
    public boolean isVisible() {
        return !isBlind;
    }

    /**
     * 게시글 필수 데이터 유효성 검증.
     *
     * @throws IllegalStateException 제목이나 본문이 null이거나 비어있을 경우 발생.
     */
    public void validate() {
        if (title == null || title.trim().isEmpty()) {
            throw new IllegalStateException("Article title cannot be null or empty");
        }
        if (body == null || body.trim().isEmpty()) {
            throw new IllegalStateException("Article body cannot be null or empty");
        }
    }
}