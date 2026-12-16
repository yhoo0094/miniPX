import { ItemBase } from './item.base.type';

// 서버에서 조회한 뒤에만 채워지는 값
type ServerOnlyKey = 'unitPrice' | 'fstRegSeq' | 'fstRegDtti' | 'lstUpdDtti' | 'lstUpdSeq';

export interface ItemDetail extends Omit<ItemBase, 'itemSeq' | ServerOnlyKey>, Partial<Pick<ItemBase, ServerOnlyKey>> {
    itemSeq: number | '';   //신규 등록이면 빈 값
    imgPath: string;
    cnt: number;        //구매 개수
}