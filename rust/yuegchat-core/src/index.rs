//! 轻量倒排检索：字符 bigram → 文档下标，O(1) 命中 + 打分排序
//! 用于好友/消息/话题的本地搜索，替代每页全表扫描 + contains 的 O(n·m) 线性比对。

use std::collections::HashMap;

pub struct InvertedIndex {
    postings: HashMap<String, Vec<usize>>,
    docs: Vec<String>,
}

impl InvertedIndex {
    pub fn new() -> Self { InvertedIndex { postings: HashMap::new(), docs: Vec::new() } }

    pub fn add(&mut self, doc: &str) -> usize {
        let id = self.docs.len();
        self.docs.push(doc.to_string());
        for g in grams(doc) { self.postings.entry(g).or_insert_with(Vec::new).push(id); }
        id
    }

    pub fn len(&self) -> usize { self.docs.len() }

    /// 返回按匹配分降序的文档下标（最多 limit 条）
    pub fn search(&self, query: &str, limit: usize) -> Vec<usize> {
        let q: Vec<String> = grams(query);
        if q.is_empty() { return Vec::new(); }
        let mut score: HashMap<usize, f64> = HashMap::new();
        for g in &q {
            if let Some(ids) = self.postings.get(g) {
                let w = 1.0 / (ids.len() as f64).sqrt().max(1.0);   // 罕见 gram 权重更高
                for &id in ids { *score.entry(id).or_insert(0.0) += w; }
            }
        }
        let mut v: Vec<(usize, f64)> = score.into_iter().collect();
        v.sort_by(|a, b| b.1.partial_cmp(&a.1).unwrap_or(std::cmp::Ordering::Equal)
                  .then_with(|| a.0.cmp(&b.0)));
        v.into_iter().take(limit).map(|(i, _)| i).collect()
    }

    pub fn doc(&self, id: usize) -> Option<&str> { self.docs.get(id).map(|s| s.as_str()) }
}

fn grams(s: &str) -> Vec<String> {
    let cs: Vec<char> = s.to_lowercase().chars().collect();
    if cs.len() < 2 { return cs.iter().map(|c| c.to_string()).collect(); }
    (0..cs.len() - 1).map(|i| format!("{}{}", cs[i], cs[i + 1])).collect()
}

/// 单条候选的相关性打分（JNI 直接可用，无需回传索引）
pub fn score(query: &str, candidate: &str) -> i32 {
    let q = query.to_lowercase();
    let c = candidate.to_lowercase();
    if q.is_empty() { return 0; }
    if c.contains(&q) { return 1000 - (c.len() - q.len()) as i32; }
    let qs: Vec<String> = grams(&q);
    let cs: Vec<String> = grams(&c);
    let mut hit = 0;
    for g in &qs { if cs.contains(g) { hit += 1; } }
    if qs.is_empty() { return 0; }
    (hit * 100 / qs.len()) as i32
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn index_ranks() {
        let mut i = InvertedIndex::new();
        i.add("林囚宇"); i.add("张三丰"); i.add("林小雨");
        let r = i.search("林囚", 3);
        assert!(!r.is_empty());
        assert_eq!(i.doc(r[0]), Some("林囚宇"));
    }
    #[test]
    fn score_orders() {
        assert!(score("林囚", "林囚宇") > score("林囚", "张三丰"));
        assert_eq!(score("", "x"), 0);
    }
}
