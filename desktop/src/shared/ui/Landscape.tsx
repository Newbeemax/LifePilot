export function Landscape() {
  return (
    <svg
      className="landscape"
      aria-hidden="true"
      viewBox="0 0 400 600"
      preserveAspectRatio="xMidYMax slice"
    >
      <defs>
        <linearGradient id="sky" x2="0" y2="1">
          <stop stopColor="#d1eee9" />
          <stop offset=".62" stopColor="#fdf2d7" />
        </linearGradient>
        <linearGradient id="lake" x2="0" y2="1">
          <stop stopColor="#f9e6b7" />
          <stop offset=".45" stopColor="#a0d9cc" />
          <stop offset="1" stopColor="#61aca3" />
        </linearGradient>
      </defs>
      <path fill="url(#sky)" d="M0 0h400v600H0z" />
      <circle cx="231" cy="330" r="65" fill="#fff9df" />
      <path
        d="M-30 225h129m-36-11h85m146 91h95m-68-11h104"
        stroke="#fff"
        opacity=".6"
        strokeWidth="3"
        strokeLinecap="round"
      />
      <path
        d="M0 368 51 331 66 336 108 302 152 344 176 332 216 365 299 299 330 318 373 277 420 314V420H0Z"
        fill="#b5d9cc"
      />
      <path d="m0 340 49 25 22-9 91 49 64-23 38 4 91-47 45-9v93H0Z" fill="#7dbcb0" />
      <path
        d="M0 365Q65 375 151 428L0 446ZM400 354Q306 382 260 424L400 439Z"
        fill="#438d87"
      />
      <path fill="url(#lake)" d="M0 411h400v189H0z" />
      <path
        stroke="#fff8dc"
        strokeWidth="3"
        strokeLinecap="round"
        opacity=".85"
        d="M198 421h51m-37 9h50m-81 11h54m-17 14h26m-50 12h31m-40 24h16"
      />
      <path d="M0 410q68 9 110 44l-110 7ZM400 404q-88 22-120 66l120 10Z" fill="#3c8c84" />
      <path d="M0 469Q125 486 201 551Q322 487 400 486V600H0Z" fill="#226d69" />
      <path d="M0 493Q86 507 213 574Q340 525 400 530V600H0Z" fill="#104f51" />
      <path
        d="M-12 300C111 229 195 321 177 263S97 297 213 231Q245 212 265 176"
        stroke="#478f86"
        opacity=".9"
        strokeWidth="2.2"
        strokeDasharray="6 8"
        strokeLinecap="round"
        fill="none"
      />
      <g transform="translate(224 122) rotate(7 39 32)">
        <path d="M0 35 99 0 65 85 45 54Z" fill="#fff" />
        <path d="M45 54 99 0 39 49 42 70Z" fill="#196f68" />
        <path d="M45 54 99 0 65 85Z" fill="#79cabb" />
        <path d="m42 70 3-16 8 12Z" fill="#0b5551" />
      </g>
    </svg>
  );
}
