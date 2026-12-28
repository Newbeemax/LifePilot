// Decorative icons are shared by form controls and task rows. The controls provide their accessible names.
const paths = {
  plus: "M12 5v14M5 12h14",
  options: "M3 7h4m4 0h10M3 17h10m4 0h4M7 5h4v4H7zM13 15h4v4h-4z",
  check: "m5 12 4 4 10-10",
  clock: "M21 12a9 9 0 1 1-18 0 9 9 0 0 1 18 0ZM12 7v5l3 2",
  edit: "m4 16 12-12a2 2 0 0 1 3 0l1 1a2 2 0 0 1 0 3L8 20l-5 1 1-5ZM14 6l4 4",
  refresh: "M21 10a9 9 0 1 0-1 7M21 4v6h-6",
  start: "M7 4l12 8-12 8z",
  pause: "M8 5v14m8-14v14",
  back: "M4 10h9a6 6 0 0 1 0 12M10 4l-6 6 6 6",
};
export function Icon({ name }: { name: keyof typeof paths }) {
  return (
    <svg
      width="17"
      height="17"
      viewBox="0 0 24 24"
      fill="none"
      stroke="currentColor"
      strokeWidth="1.8"
      strokeLinecap="round"
      strokeLinejoin="round"
      aria-hidden="true"
    >
      <path d={paths[name]} />
    </svg>
  );
}
