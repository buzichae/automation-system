import { StrictMode } from "react";
import { createRoot } from "react-dom/client";
import "./index.css";
import App from "./app/App";
import { env } from "./config/env";
import { syncThemeClass } from "./stores/theme";

// 화면을 그리기 전에 테마 클래스를 붙여 첫 화면이 깜빡이지 않게 한다
syncThemeClass();

async function enableMocking() {
  if (!env.useMock) return;
  const { startMockWorker } = await import("./mocks/browser");
  await startMockWorker();
}

void enableMocking().then(() => {
  createRoot(document.getElementById("root")!).render(
    <StrictMode>
      <App />
    </StrictMode>,
  );
});
