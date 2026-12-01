# Recipe-link evaluation

Run 2026-12-01 against `http://localhost:8090`. Labels: the canonical catalog ingredients in each
recipe's printed ingredient list (`recipe-links.csv`). Ingredients the catalog does not have are
left out of the labels. Scores compare the set of catalog ingredients in the proposal with the labels.

| Type | Links | Micro precision | Micro recall | Micro F1 | Mean F1 | Target | Median time |
|---|---|---|---|---|---|---|---|
| web | 20 | 0.92 | 0.80 | **0.85** | 0.83 | 0.85 (met) | 1.0 s |
| video | 10 | 0.93 | 0.75 | **0.83** | 0.83 | 0.70 (met) | 22.4 s |

## Per link

| Id | F1 | Missed | Extra | Lines | Time | Note |
|---|---|---|---|---|---|---|
| [W01](https://www.recipetineats.com/coconut-chicken-curry-quick-easy/) | 0.70 | chicken thigh, chickpeas, cilantro, rice, yogurt | cream, vegetable oil | 13 | 1.0 s |  |
| [W02](https://www.simplyrecipes.com/recipes/perfect_guacamole/) | 0.92 | black pepper | - | 7 | 1.0 s |  |
| [W03](https://www.bbcgoodfood.com/recipes/easy-pancakes) | 0.67 | lemon, sugar, vegetable oil | - | 4 | 1.0 s |  |
| [W04](https://www.indianhealthyrecipes.com/chana-masala/) | 0.92 | ginger | peas | 19 | 1.0 s |  |
| [W05](https://www.bbcgoodfood.com/recipes/mushroom-risotto) | 0.93 | parsley | - | 10 | 1.0 s |  |
| [W06](https://www.indianhealthyrecipes.com/palak-paneer-recipe-easy-paneer-recipes-step-by-step-pics/) | 0.91 | ginger | peas | 17 | 1.0 s |  |
| [W07](https://www.simplyrecipes.com/recipes/banana_bread/) | 0.91 | salt | - | 7 | 1.0 s |  |
| [W08](https://minimalistbaker.com/tofu-that-tastes-good-stir-fry/) | 0.62 | beans, rice, tofu | peas, vegetable oil | 9 | 1.0 s |  |
| [W09](https://japan.recipetineats.com/teriyaki-salmon/) | 0.75 | beans, tomato | - | 6 | 1.0 s |  |
| [W10](https://www.loveandlemons.com/overnight-oats-recipe/) | 0.40 | apple, oats, peanut butter, salt, strawberry | milk | 10 | 1.0 s |  |
| [W11](https://www.loveandlemons.com/quinoa-salad-recipe/) | 0.82 | black pepper, chickpeas, garlic | - | 12 | 1.0 s |  |
| [W12](https://www.recipetineats.com/egg-fried-rice/) | 0.94 | - | black pepper | 13 | 1.0 s |  |
| [W13](https://www.simplyrecipes.com/easy-chicken-noodle-soup-recipe-5102214) | 0.80 | black pepper, parsley, salt | chicken breast | 10 | 1.0 s |  |
| [W14](https://minimalistbaker.com/warming-1-pot-chickpea-curry/) | 0.85 | cilantro, onion, rice | black pepper | 18 | 1.0 s |  |
| [W15](https://www.loveandlemons.com/zucchini-fritters/) | 0.93 | black pepper | - | 9 | 1.0 s |  |
| [W16](https://www.indianhealthyrecipes.com/dal-tadka/) | 0.90 | - | mustard, peas, shrimp | 25 | 1.0 s |  |
| [W17](https://www.bbcgoodfood.com/recipes/blueberry-muffin) | 1.00 | - | - | 10 | 1.0 s |  |
| [W18](https://www.indianhealthyrecipes.com/aloo-gobi-recipe/) | 0.96 | lemon | - | 18 | 1.0 s |  |
| [W19](https://www.bbcgoodfood.com/recipes/spinach-omelette) | 0.88 | cheese, spinach | - | 12 | 1.0 s |  |
| [W20](https://www.recipetineats.com/garlic-prawns-shrimp/) | 0.88 | bread, shrimp | - | 9 | 1.0 s |  |
| [V01](https://www.youtube.com/watch?v=a03U45jFxOI) | 0.87 | ginger, salt, vegetable oil | - | 14 | 3.1 s |  |
| [V02](https://www.youtube.com/watch?v=UmTqq_o6FSI) | 0.91 | salt | - | 5 | 3.1 s |  |
| [V03](https://www.youtube.com/watch?v=_RLAr4Mslic) | 0.80 | cumin, ginger, tomato | peas | 16 | 3.1 s |  |
| [V04](https://www.youtube.com/watch?v=ZTgVFe4_H-s) | 0.84 | cabbage, green onion, salt | - | 9 | 22.4 s |  |
| [V05](https://www.youtube.com/watch?v=5dybdeTylz0) | 0.92 | - | chicken breast, corn | 18 | 29.4 s |  |
| [V06](https://www.youtube.com/watch?v=tHVzFLtvbGQ) | 0.93 | - | black pepper | 8 | 17.2 s |  |
| [V07](https://www.youtube.com/watch?v=k4Su_9NdraE) | 0.82 | chili powder, cilantro | peas | 15 | 27.4 s |  |
| [V08](https://www.youtube.com/watch?v=KSZHRPhJmiQ) | 0.67 | basil, cilantro, cream, garlic, salt, sugar | - | 7 | 28.4 s |  |
| [V09](https://www.youtube.com/watch?v=bUounn_Bmy4) | 0.75 | chili powder, cilantro, cream, garam masala, salt, sugar | - | 23 | 55.6 s |  |
| [V10](https://www.youtube.com/watch?v=mdT3tFEug00) | 0.80 | black pepper, canned tomatoes, salt | tomato | 13 | 4.1 s |  |
