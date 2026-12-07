const { defineConfig, devices } = require("@playwright/test");

module.exports = defineConfig({
  testDir: "./tests/browser",
  fullyParallel: false,
  workers: 1,
  use: { baseURL: "http://127.0.0.1:18184", trace: "retain-on-failure" },
  projects: [
    { name: "desktop", use: { ...devices["Desktop Chrome"] } },
    { name: "mobile", use: { ...devices["iPhone 13"], defaultBrowserType: "chromium" } }
  ],
  webServer: {
    command: "java -jar target/library-0.0.1-SNAPSHOT.jar",
    url: "http://127.0.0.1:18184/api/health",
    timeout: 90000,
    reuseExistingServer: false,
    env: {
      JAVA_TOOL_OPTIONS: "", JDK_JAVA_OPTIONS: "", _JAVA_OPTIONS: "",
      PORT: "18184", BIND_ADDRESS: "127.0.0.1",
      DATABASE_URL: "jdbc:h2:mem:browser;MODE=MySQL;DB_CLOSE_DELAY=-1",
      DATABASE_USERNAME: "sa", DATABASE_PASSWORD: "",
      ADMIN_EMAIL: "owner@example.test", ADMIN_PASSWORD: "browser-fixture-password",
      DEMO_CATALOGUE: "true", SPRING_PROFILES_ACTIVE: "",
      RAZORPAY_KEY_ID: "", RAZORPAY_KEY_SECRET: "", RAZORPAY_WEBHOOK_SECRET: "",
      RESEND_API_KEY: "", TWILIO_ACCOUNT_SID: "", SHIPROCKET_TOKEN: ""
    }
  }
});
