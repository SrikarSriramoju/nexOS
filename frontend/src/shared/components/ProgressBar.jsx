import { forwardRef } from 'react'
import { TrendingUp, TrendingDown, Minus } from 'lucide-react'

/**
 * A progress bar component with customizable colors and styles
 */
export const ProgressBar = forwardRef(
  ({ value, max = 100, className = '', color = 'primary', size = 'md', showLabel = false, labelClassName = '', ...props }, ref) => {
    const percentage = Math.min(Math.max((value / max) * 100, 0), 100)

    const colorClasses = {
      primary: 'bg-nexos-accent',
      success: 'bg-nexos-success',
      warning: 'bg-nexos-warning',
      danger: 'bg-nexos-danger',
    }

    const sizeClasses = {
      sm: 'h-1.5',
      md: 'h-2.5',
      lg: 'h-4',
      xl: 'h-6',
    }

    return (
      <div className={`w-full ${className}`} ref={ref} {...props}>
        <div className={`relative w-full bg-nexos-border rounded-full overflow-hidden ${sizeClasses[size]}`}>
          <div
            className={`${colorClasses[color]} h-full rounded-full transition-all duration-500 ease-out`}
            style={{ width: `${percentage}%` }}
            role="progressbar"
            aria-valuenow={percentage}
            aria-valuemin={0}
            aria-valuemax={100}
            aria-label={`${percentage}% complete`}
          />
        </div>
        {showLabel && (
          <div className={`mt-1 text-xs font-medium ${labelClassName}`}>
            {percentage.toFixed(1)}%
          </div>
        )}
      </div>
    )
  }
)

ProgressBar.displayName = 'ProgressBar'

/**
 * Circular progress indicator for dashboard stat cards
 */
export const CircularProgress = forwardRef(
  ({ value, max = 100, size = 80, strokeWidth = 6, className = '', color = 'primary', showValue = true, children, ...props }, ref) => {
    const percentage = Math.min(Math.max((value / max) * 100, 0), 100)
    const radius = (size - strokeWidth) / 2
    const circumference = 2 * Math.PI * radius
    const offset = circumference - (percentage / 100) * circumference

    const colorClasses = {
      primary: 'stroke-nexos-accent',
      success: 'stroke-nexos-success',
      warning: 'stroke-nexos-warning',
      danger: 'stroke-nexos-danger',
    }

    return (
      <div className={`relative inline-flex items-center justify-center ${className}`} ref={ref} {...props}>
        <svg width={size} height={size} className="transform -rotate-90">
          {/* Background circle */}
          <circle
            cx={size / 2}
            cy={size / 2}
            r={radius}
            fill="none"
            stroke="currentColor"
            strokeWidth={strokeWidth}
            className="text-nexos-border"
          />
          {/* Progress circle */}
          <circle
            cx={size / 2}
            cy={size / 2}
            r={radius}
            fill="none"
            strokeWidth={strokeWidth}
            strokeDasharray={circumference}
            strokeDashoffset={offset}
            strokeLinecap="round"
            className={`${colorClasses[color]} transition-all duration-500 ease-out`}
          />
        </svg>

        {showValue && (
          <div className="absolute inset-0 flex flex-col items-center justify-center">
            <span className="text-2xl font-bold text-nexos-text-primary">
              {percentage.toFixed(0)}%
            </span>
            {children && <span className="text-xs text-nexos-text-secondary">{children}</span>}
          </div>
        )}
      </div>
    )
  }
)

CircularProgress.displayName = 'CircularProgress'