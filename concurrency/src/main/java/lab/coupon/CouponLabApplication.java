// concurrency/src/main/java/lab/coupon/CouponLabApplication.java
package lab.coupon;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
public class CouponLabApplication {
    public static void main(String[] args) {
        SpringApplication.run(CouponLabApplication.class, args);
    }
}
