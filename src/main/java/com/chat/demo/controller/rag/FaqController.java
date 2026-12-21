package com.chat.demo.controller.rag;

import java.util.List;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;

import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.chat.demo.dto.FaqRequest;
import com.chat.demo.dto.FaqResponse;
import com.chat.demo.service.rag.FaqService;

import lombok.RequiredArgsConstructor;
import com.chat.demo.exception.ResourceNotFoundException;


@RestController
@RequestMapping("/api/faqs")
@RequiredArgsConstructor
public class FaqController {

	private final FaqService faqServ;


	// crear o guardar un faq
	@PostMapping
	  @PreAuthorize("hasAnyRole('ADMIN')")
	public FaqResponse faqSave(@RequestBody FaqRequest request) {
		return faqServ.save(request);
	}


	// modificar un faq
	@PutMapping("/{id}")
	  @PreAuthorize("hasAnyRole('ADMIN')")
	public FaqResponse faqUpdate(@PathVariable Long id , @RequestBody FaqRequest request) {

		 return faqServ.update(id, request);
	}

	//Buscar un faq mediante su id

	@GetMapping("/{id}")
	@PreAuthorize("hasAnyRole('ADMIN')")
	public FaqResponse faqFoundById(@PathVariable Long id){
		return faqServ.findById(id)
		        .orElseThrow(() -> new ResourceNotFoundException("FAQ not found"));
	}

	// buscar un faq a partir de una pregunta


	@GetMapping("/question/{question}")
	@PreAuthorize("hasAnyRole('ADMIN')")
	public FaqResponse faqFoundByQuestionId(@PathVariable String question){
		return faqServ.findByQuestion(question)
		        .orElseThrow(() -> new ResourceNotFoundException("FAQ not found"));
	}

	// buscar y listar faqs por organizacion

	@GetMapping("/organization/{organizationId}")
	@PreAuthorize("hasAnyRole('ADMIN')")
	public List<FaqResponse> faqFoundByOrganizationId(@PathVariable Long organizationId){
		// El service valida que organizationId sea el de la propia organización.
		return faqServ.findByOrganization(organizationId);
	}

	// buscar y lisstar faqs por area

	@GetMapping("/area/{areaId}")
	@PreAuthorize("hasAnyRole('ADMIN')")
	public List<FaqResponse> faqFoundByAreaId(@PathVariable Long areaId){
		// El service valida que el área pertenezca a la propia organización.
		return faqServ.findByArea(areaId);
	}
	
	
	// buscar y listar faqs activos
	
	@GetMapping("/")
	@PreAuthorize("hasAnyRole('ADMIN')")
	public List<FaqResponse> faqListActive(){
		return faqServ.findActive();
	}
	
	//eliminar un faq
	
	@DeleteMapping("/{id}")
	@PreAuthorize("hasAnyRole('ADMIN')")
	public void faqDelete(@PathVariable Long id){
		 faqServ.delete(id);
	}
	
	
}