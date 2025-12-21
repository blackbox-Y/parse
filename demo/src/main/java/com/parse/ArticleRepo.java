package com.parse;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import com.parse.entity.Article;


@Repository
public interface ArticleRepo extends JpaRepository <Article, Long> {
	
	public Article findByTitle (String title);
	
	public Page <Article> findPage (Pageable pageable);
}
