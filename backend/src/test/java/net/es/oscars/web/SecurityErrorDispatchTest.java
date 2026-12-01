package net.es.oscars.web;

import jakarta.servlet.DispatcherType;
import jakarta.servlet.Filter;
import net.es.oscars.app.props.AuthProperties;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit4.SpringRunner;
import org.springframework.test.context.web.WebAppConfiguration;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

import static org.mockito.Mockito.mock;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.setup.MockMvcBuilders.webAppContextSetup;

@RunWith(SpringRunner.class)
@WebAppConfiguration
@ContextConfiguration(classes = SecurityErrorDispatchTest.TestConfig.class)
public class SecurityErrorDispatchTest {
    @Autowired WebApplicationContext context;
    MockMvc mvc;

    @Before
    public void setup() {
        mvc = webAppContextSetup(context)
                .addFilters(context.getBean("springSecurityFilterChain", Filter.class)).build();
    }

    @Test
    public void errorDispatchCanRenderError() throws Exception {
        mvc.perform(get("/error").with(request -> { request.setDispatcherType(DispatcherType.ERROR); return request; })).andExpect(status().isOk());
    }

    @Test
    public void directRequestsStillDenied() throws Exception {
        mvc.perform(get("/error")).andExpect(status().isForbidden());
        mvc.perform(get("/other")).andExpect(status().isForbidden());
    }

    @Configuration
    @EnableWebMvc
    @Import({SecurityConfig.class, ErrorController.class})
    static class TestConfig {
        @Bean AuthProperties authProperties() { return mock(AuthProperties.class); }
    }

    @RestController
    static class ErrorController {
        @GetMapping("/error") String error() { return "error"; }
    }
}
