package kr.spotly;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
public class SpotlyApplication {
    public static void main(String[] args) {
        SpringApplication.run(SpotlyApplication.class, args);
    }
}
