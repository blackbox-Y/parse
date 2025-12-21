package com.parse.service;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;

import com.parse.ArticleRepo;
import com.parse.entity.Article;

import lombok.AllArgsConstructor;

@Service
@AllArgsConstructor
public class RootService {
	
	private ArticleRepo repo;
	
	public void save (Article article) {
		repo.save(article);
	}
	
	public Article findByTitle (String title) {
		return repo.findByTitle(title);
	}
	
	public Page <Article> findAll (int PageNumber) {
		Pageable pageable = PageRequest.of(PageNumber, 20);
		return repo.findPage(pageable);
	}
	
}
