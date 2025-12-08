package com.ll;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.*; // 모든 롬복 어노테이션 import

import java.time.LocalDateTime;

@Getter
@Setter
@ToString
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class Article {
    private Long id;
    private LocalDateTime createdDate;
    private LocalDateTime modifiedDate;
    private String title;
    private String body;

    @JsonProperty("isBlind")
    private boolean isBlind;
}