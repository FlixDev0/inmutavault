package flixstack.inmutavault;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;


@SpringBootApplication
@EnableScheduling
public class InmutavaultApplication {

	public static void main(String[] args) {
		SpringApplication.run(InmutavaultApplication.class, args);
	}

}
