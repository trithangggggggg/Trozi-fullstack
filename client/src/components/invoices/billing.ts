export const money = (n: number) => n.toLocaleString('vi-VN') + ' đ';
export const dateVN = (date: string) => date.split('-').reverse().join('/');
export const meterLabels = {
  electricityStart: 'Điện đầu kỳ', electricityEnd: 'Điện cuối kỳ',
  waterStart: 'Nước đầu kỳ', waterEnd: 'Nước cuối kỳ',
};
export type Readings = Record<keyof typeof meterLabels, number>;
