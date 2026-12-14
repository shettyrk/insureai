type BrandProps = {
  compact?: boolean;
  className?: string;
};

export function Brand({ compact = false, className = "" }: BrandProps) {
  return (
    <span className={`brand ${className}`} aria-label="InsureAI">
      <span className="brand-mark" aria-hidden="true">
        <i />
      </span>
      {!compact && (
        <span aria-hidden="true">
          Insure<span className="brand-ai">AI</span>
        </span>
      )}
    </span>
  );
}

export default Brand;
