package com.returna.oraclepossim;

import com.returna.oraclepossim.service.behaviour.BehaviourPolicy;
import com.returna.oraclepossim.service.restriction.RestrictionPolicy;
import com.returna.oraclepossim.service.returns.BlindReturnPolicy;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;

@SpringBootApplication
@EnableConfigurationProperties({BehaviourPolicy.class, RestrictionPolicy.class, BlindReturnPolicy.class})
public class PosSimApplication {

    public static void main(String[] args) {
        SpringApplication.run(PosSimApplication.class, args);
    }

}
