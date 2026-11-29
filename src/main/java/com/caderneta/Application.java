package com.caderneta;

import com.br.azevedo.security.EnableCors;
import com.br.azevedo.security.EnableSecurity;
import com.br.azevedo.utils.mensagemUtils.EnableI18N;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.autoconfigure.data.redis.RedisRepositoriesAutoConfiguration;
import org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration;

@EnableCors
@EnableI18N
@EnableSecurity
@SpringBootApplication(exclude = {
		DataSourceAutoConfiguration.class,
		RedisRepositoriesAutoConfiguration.class
})
public class Application {

	public static void main(String[] args) {
		SpringApplication.run(Application.class, args);
	}
}
