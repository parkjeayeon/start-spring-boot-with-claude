package com.pyj.playground.domain.post;

import com.pyj.playground.domain.post.dto.PostResponse;
import com.pyj.playground.domain.post.entity.Post;
import org.mapstruct.Mapper;
import org.mapstruct.MappingConstants;

import java.util.List;

@Mapper(componentModel = MappingConstants.ComponentModel.SPRING)
public interface PostMapper {

    PostResponse toResponse(Post post);

    List<PostResponse> toResponses(List<Post> posts);
}