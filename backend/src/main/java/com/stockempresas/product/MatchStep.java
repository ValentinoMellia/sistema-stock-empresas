package com.stockempresas.product;

import java.util.List;
import java.util.Map;

/** One way to know in which product of the receiver each line enters. ProductMatcher puts them in order. */
interface MatchStep {

	/** The product of each line that this step resolves, by the id of the line. The rest go to the next step. */
	Map<Long, Product> match(Long companyId, List<ReceivedItem> pending);

}
