const Icon = ({ d }: { d: string }) => (
  <svg viewBox="0 0 24 24" width="24" height="24" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">
    <path d={d} />
  </svg>
);

export const SettingsIcon = () => <Icon d="M4 7h9M19 7h1M4 17h1M11 17h9M16 4.5a2.5 2.5 0 1 1 0 5 2.5 2.5 0 0 1 0-5ZM8 14.5a2.5 2.5 0 1 1 0 5 2.5 2.5 0 0 1 0-5Z" />;
export const AddIcon = () => <Icon d="M12 5v14M5 12h14" />;
export const CloseIcon = () => <Icon d="M6 6l12 12M18 6L6 18" />;
export const UndoIcon = () => <Icon d="M8 5L4 9l4 4M4 9h10a5.5 5.5 0 0 1 0 11h-3" />;
export const SoundIcon = () => <Icon d="M4 10v4h3.5L12 18V6L7.500 10H4ZM15.500 9.200a4 4 0 0 1 0 5.600M18 6.500a8 8 0 0 1 0 11" />;
export const DoneIcon = () => <Icon d="M5 12.500l4.500 4.500L19 7.500" />;
export const AgainIcon = () => <Icon d="M19 12a7 7 0 1 1-2.200-5.100M19 4v4h-4" />;
export const EditIcon = () => <Icon d="M5 19l1-4L16 5l3 3L9 18l-4 1ZM14 7l3 3" />;
export const DrawIcon = () => <Icon d="M4 5h16v14H4ZM4 16l4.500-4.500 4 4 2.500-2.500 5 5M15.500 8.500h.01" />;
export const WordsIcon = () => <Icon d="M9 6h11M9 12h11M9 18h11M4.500 6h.01M4.500 12h.01M4.500 18h.01" />;
export const BackIcon = () => <Icon d="M14.500 5l-7 7 7 7" />;
export const LinkIcon = () => <Icon d="M9 6H6v12h12v-3M13 5h6v6M19 5l-8 8" />;
