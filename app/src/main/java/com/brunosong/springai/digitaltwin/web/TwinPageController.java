package com.brunosong.springai.digitaltwin.web;

import com.brunosong.springai.digitaltwin.persona.PersonaResources;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;

@Controller
public class TwinPageController {

    private final PersonaResources resources;

    public TwinPageController(PersonaResources resources) {
        this.resources = resources;
    }

    @GetMapping("/twin")
    public String twin(Model model) {
        model.addAttribute("name", resources.name());
        model.addAttribute("fullName", resources.fullName());
        return "twin";
    }
}
