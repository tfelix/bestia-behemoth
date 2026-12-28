package net.bestia.login.terms

import org.springframework.stereotype.Controller
import org.springframework.ui.Model
import org.springframework.web.bind.annotation.GetMapping

/** Needs no login session: the terms have to stay readable long after the sign-up. */
@Controller
class TermsPageController {

  @GetMapping("/terms")
  fun page(model: Model): String {
    model.addAttribute("version", TermsOfUse.VERSION)

    return "terms"
  }
}
