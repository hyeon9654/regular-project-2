package internal.account;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Import;

// Exercise the existing account creation service only in disposable PostgreSQL.
@TestConfiguration(proxyBeanMethods = false)
@Import({AccountReadController.class, AccountController.class, AccountService.class, AccountNoMaker.class})
public class AccountReadFixture {}
