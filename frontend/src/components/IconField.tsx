import React from 'react';

interface IconFieldProps extends React.InputHTMLAttributes<HTMLInputElement> {
  icon: React.ReactNode;
  containerClassName?: string;
}

/**
 * Text input with a leading icon inside the box.
 * Icon stays visible; text is inset via left padding so it never overlaps.
 * Padding: .5rem .75rem .5rem 2.5rem
 */
const IconField = React.forwardRef<HTMLInputElement, IconFieldProps>(
  ({ icon, className = '', containerClassName = '', style, ...inputProps }, ref) => {
    return (
      <div className={`relative w-full ${containerClassName}`}>
        <span className="pointer-events-none absolute inset-y-0 left-0 z-10 flex items-center pl-3 text-gray-400">
          {icon}
        </span>
        <input
          ref={ref}
          {...inputProps}
          style={{
            padding: '0.5rem 0.75rem 0.5rem 2.5rem',
            ...style,
          }}
          className={`w-full border rounded-lg bg-white focus:ring-2 focus:ring-blue-500 outline-none ${className}`}
        />
      </div>
    );
  }
);

IconField.displayName = 'IconField';

export default IconField;
