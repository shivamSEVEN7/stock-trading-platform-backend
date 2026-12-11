package com.trading.userservice.config;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Contact;
import io.swagger.v3.oas.models.info.Info;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.modelmapper.ModelMapper;
import ua_parser.Parser;

@Configuration
public class ProjectConfig {
    @Bean
    public OpenAPI openAPI() {
        return new OpenAPI()
                .info(
                        new Info()
                                .title("Tradely - Trade Smarter. Move Faster")
                                .description("REST API for Tradely")

                                .version("1.0.0")
                                .contact(new Contact()
                                        .name("Tradely")
                                        .email("support@tradely.com")
                                        .url("https://tradely.com")
                                )


                );


    }
    @Bean
    public ModelMapper modelMapper() {
        return new ModelMapper();
    }
    @Bean
    public Parser parser(){return new Parser();}


}
