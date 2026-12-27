import { BrandMark } from "../shared/ui/BrandMark";

type AppProps = Readonly<{ version: string }>;

export function App({ version }: AppProps) {
  return (
    <main className="grid min-h-screen place-items-center text-ink">
      <div className="text-center">
        <BrandMark />
        <h1 className="mt-5 text-4xl font-semibold tracking-tight">LifePilot</h1>
        <p className="mt-3 text-xs font-semibold tracking-[0.22em] text-muted">
          DESKTOP · {version}
        </p>
      </div>
    </main>
  );
}
