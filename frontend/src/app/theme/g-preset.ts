import { definePreset } from '@primeuix/themes';
import Aura from '@primeuix/themes/aura';

/**
 * "Çek koçanı" (cheque counterfoil): paper surfaces, İmza mavisi (signature blue) as the only accent.
 * PrimeNG draws the standard controls from these tokens; the app's own pieces read the
 * same values from the CSS custom properties in styles.css.
 */
export const GPreset = definePreset(Aura, {
  primitive: {
    borderRadius: { none: '0', xs: '2px', sm: '4px', md: '6px', lg: '6px', xl: '8px' }
  },
  semantic: {
    primary: {
      50: '#E6EDF8', 100: '#C9D8F0', 200: '#A3BCE4', 300: '#6F94D1', 400: '#3F6BBA',
      500: '#1F4FA3', 600: '#173D80', 700: '#12306A', 800: '#0D2550', 900: '#091A38', 950: '#050F22'
    },
    focusRing: { width: '2px', style: 'solid', color: '{primary.500}', offset: '2px' },
    colorScheme: {
      light: {
        surface: {
          0: '#FFFFFF', 50: '#FAFCFB', 100: '#F2F6F4', 200: '#DCE4E0', 300: '#C8D3CD',
          400: '#9AA8A1', 500: '#7A8A82', 600: '#56605B', 700: '#3E4743', 800: '#2A312E',
          900: '#1A1F1C', 950: '#0F1311'
        },
        primary: { color: '{primary.500}', contrastColor: '#FFFFFF', hoverColor: '{primary.600}', activeColor: '{primary.700}' },
        highlight: { background: '{primary.50}', focusBackground: '{primary.100}', color: '#1A1F1C', focusColor: '#1A1F1C' },
        text: { color: '#1A1F1C', hoverColor: '#0F1311', mutedColor: '#56605B', hoverMutedColor: '#2A312E' },
        content: { background: '#FAFCFB', hoverBackground: '#EFF4F1', borderColor: '#C8D3CD', color: '{text.color}', hoverColor: '{text.hover.color}' },
        formField: {
          background: '#FFFFFF', disabledBackground: '#EEF3F0', filledBackground: '#FFFFFF',
          borderColor: '#7A8A82', hoverBorderColor: '#1A1F1C', focusBorderColor: '{primary.500}',
          invalidBorderColor: '#A4262C', color: '#1A1F1C', disabledColor: '#56605B',
          placeholderColor: '#56605B', floatLabelColor: '#56605B', iconColor: '#56605B'
        }
      }
    }
  }
});
