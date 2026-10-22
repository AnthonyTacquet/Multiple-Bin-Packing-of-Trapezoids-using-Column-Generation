#include "reader.hpp"
#include <string>
#include <fstream>

void reader::readFile(const std::string& filename) {
    std::ifstream file(filename);
    std::string line;

    if (!file)
        throw std::runtime_error("Could not open file: " + filename);

    // Iterate over each line in the csv
    while(getline(file, line)) {
        // Tokenize a line
        std::string original = line;
        std::vector<std::string> tokens;

        std::string delimiter = ",";
        size_t pos = 0;

        while ((pos = line.find(delimiter)) != std::string::npos) {
            std::string token = line.substr(0, pos);
            tokens.push_back(token);
            line.erase(0, pos + delimiter.length());
        }
        tokens.push_back(line);

        // Check validity of the tokens and create trapezoid
        if (tokens.size() != 3)
            throw std::runtime_error("Invalid amount of tokens in line (should be 3 {X, Y, C}): " + original);

        try {
            int X = std::stoi(tokens[0]);
            int Y = std::stoi(tokens[1]);
            int C = std::stoi(tokens[2]);

            trapezoids.emplace_back(X, Y, C);
        } catch (std::exception& e) {
            throw std::runtime_error("All tokens in line " + original + " should be integer valued.\n" + e.what() );
        }
    }

}

const std::vector<trapezoid>& reader::getTrapezoids() const {
    return trapezoids;
}
