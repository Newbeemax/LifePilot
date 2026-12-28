import { StrictMode } from "react";
import { createRoot } from "react-dom/client";
import { App } from "./app/App";
import "./styles.css";

const root = document.getElementById("root");
if (!root) {
  throw new Error("Missing LifePilot mount point #root");
}

createRoot(root).render(
  <StrictMode>
    <App version={__APP_VERSION__} />
  </StrictMode>,
);
