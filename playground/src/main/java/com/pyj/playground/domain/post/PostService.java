package com.pyj.playground.domain.post;

import com.pyj.playground.domain.post.dto.CreatePostRequest;
import com.pyj.playground.domain.post.dto.PostResponse;
import com.pyj.playground.domain.post.dto.UpdatePostRequest;
import com.pyj.playground.domain.post.entity.Post;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.NoSuchElementException;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)   // read-only by default
public class PostService {

    private final PostRepository postRepository;
    private final PostMapper postMapper;

    @Transactional                // write methods override the class default
    public PostResponse createPost(CreatePostRequest request) {
        Post post = Post.create(request.title(), request.content());
        return postMapper.toResponse(postRepository.save(post));
    }

    public PostResponse getPost(Long postId) {
        return postMapper.toResponse(findPostOrThrow(postId));
    }

    public Page<PostResponse> getPosts(Pageable pageable) {
        // Cycle 1: expose Page directly, wrap with PageResponse in Cycle 2
        return postRepository.findAll(pageable).map(postMapper::toResponse);
    }

    @Transactional
    public PostResponse updatePost(Long postId, UpdatePostRequest request) {
        Post post = findPostOrThrow(postId);
        post.update(request.title(), request.content());   // dirty checking — no save()
        return postMapper.toResponse(post);
    }

    @Transactional
    public void deletePost(Long postId) {
        postRepository.delete(findPostOrThrow(postId));
    }

    private Post findPostOrThrow(Long postId) {
        // Cycle 1: default exception (-> 500), replaced with BusinessException in Cycle 2
        return postRepository.findById(postId)
                .orElseThrow(NoSuchElementException::new);
    }
}